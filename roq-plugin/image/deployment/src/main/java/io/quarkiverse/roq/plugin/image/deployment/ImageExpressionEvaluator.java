package io.quarkiverse.roq.plugin.image.deployment;

import java.io.Reader;
import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import io.quarkiverse.roq.exception.RoqException;
import io.quarkiverse.roq.frontmatter.runtime.model.Page;
import io.quarkiverse.roq.frontmatter.runtime.model.Site;
import io.quarkiverse.roq.plugin.image.runtime.RoqImageException;
import io.quarkus.qute.CompletedStage;
import io.quarkus.qute.Engine;
import io.quarkus.qute.EngineBuilder;
import io.quarkus.qute.EvalContext;
import io.quarkus.qute.Expression;
import io.quarkus.qute.NamespaceResolver;
import io.quarkus.qute.ReflectionValueResolver;
import io.quarkus.qute.ResultNode;
import io.quarkus.qute.Results;
import io.quarkus.qute.Scope;
import io.quarkus.qute.SectionHelper;
import io.quarkus.qute.SectionHelperFactory;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateException;
import io.quarkus.qute.TemplateLocator;
import io.quarkus.qute.TemplateNode;
import io.quarkus.qute.UserTagSectionHelper;
import io.quarkus.qute.ValueResolver;
import io.quarkus.qute.Variant;
import io.quarkus.qute.deployment.TemplateExtensionMethodBuildItem;
import io.quarkus.qute.deployment.TemplatePathBuildItem;
import io.quarkus.qute.generator.ExtensionMethodGenerator.Param;
import io.quarkus.qute.runtime.QuteConfig;
import io.quarkus.qute.runtime.jsonobject.JsonObjectValueResolver;

/**
 * Renders the node enclosing an image usage against the site model at build time, with a plain Qute engine over
 * the application's own templates: Qute does the loops, conditions, lets, tags and includes, and {@code {#img}}
 * and {@code img:} are replaced by recorders that keep the value they are rendered with and render nothing.
 * <p>
 * No CDI: the model resolves through reflection, JSON and the application's {@code @TemplateExtension} methods,
 * and {@code cdi:}/{@code inject:} roots are the data files. Rendering is not strict, so anything else a rendered
 * node touches (a bean, another namespace) is not found rather than an error; only the recorded values are judged,
 * by the caller.
 */
final class ImageExpressionEvaluator {

    /** A value an image usage was rendered with: the source expression as written, the preset and glob literals. */
    record Recorded(Object value, String src, String preset, boolean glob, TemplateNode.Origin origin) {
    }

    sealed interface Result permits Values, Failed, Rejected {
    }

    /** The values recorded while rendering the node for the page (none when every loop is empty). */
    record Values(List<Recorded> values) implements Result {
    }

    /** Qute could not render the node for this page: a loop over a missing property, for instance. */
    record Failed(String message) implements Result {
    }

    /** The model rejected the expression: the page declares an image it does not have, for instance. */
    record Rejected(RoqException error) implements Result {
    }

    private static final Set<String> OWN_NAMESPACES = Set.of("img", "roq", "cdi", "inject");

    private final List<Recorded> recorded = new ArrayList<>();
    private final Engine engine;
    private final Template render;

    ImageExpressionEvaluator(QuteConfig quteConfig, List<TemplatePathBuildItem> templates, Set<String> namespaces,
            List<TemplateExtensionMethodBuildItem> extensionMethods, Map<String, Object> data) {
        EngineBuilder builder = Engine.builder().addDefaults()
                .addValueResolver(new ReflectionValueResolver())
                .addValueResolver(new JsonObjectValueResolver())
                .addNamespaceResolver(dataNamespace("cdi", data))
                .addNamespaceResolver(dataNamespace("inject", data))
                .addNamespaceResolver(NamespaceResolver.builder("img").resolveAsync(this::recordNamespace).build())
                // {roq:render}: resolves the node passed as an instance attribute, in the real resolution context
                .addNamespaceResolver(NamespaceResolver.builder("roq").resolveAsync(ctx -> ((TemplateNode) ctx
                        .getAttribute("node")).resolve(ctx.resolutionContext()).thenApply(r -> "")).build())
                .addSectionHelper(new Recorder())
                .addLocator(locator(quteConfig, templates))
                // a section the build does not know renders its content, as if it had no effect
                .computeSectionHelper(name -> context -> SectionHelper.SectionResolutionContext::execute)
                .strictRendering(false);
        for (TemplateExtensionMethodBuildItem method : extensionMethods) {
            if (!method.hasNamespace()) {
                builder.addValueResolver(extensionMethod(method));
            }
        }
        for (TemplatePathBuildItem template : templates) {
            String name = tagName(template);
            if (name != null && !name.equals("img")) {
                builder.addSectionHelper(new UserTagSectionHelper.Factory(name, template.getPath()));
            }
        }
        for (String namespace : namespaces) {
            if (!OWN_NAMESPACES.contains(namespace)) {
                builder.addNamespaceResolver(NamespaceResolver.builder(namespace)
                        .resolve(ctx -> Results.NotFound.from(ctx)).build());
            }
        }
        engine = builder.build();
        render = engine.parse("{roq:render}");
    }

    /** Renders the node at the scope origin for the page: the usages under it record their values. */
    Result evaluate(TemplateNode.Origin scope, Page page, Site site) {
        recorded.clear();
        try {
            TemplateNode node = engine.getTemplate(scope.getTemplateId())
                    .findNodes(n -> n.getOrigin().getLine() == scope.getLine()
                            && n.getOrigin().getLineCharacterStart() == scope.getLineCharacterStart())
                    .stream().findFirst().orElseThrow(() -> new IllegalStateException("No node at " + scope));
            render.instance().setAttribute("node", node).data("page", page).data("site", site).render();
            return new Values(new ArrayList<>(recorded));
        } catch (TemplateException e) {
            // a wrapped cause has no message of its own
            return new Failed(e.getMessage() != null ? e.getMessage() : String.valueOf(e.getCause()));
        } catch (RuntimeException e) {
            return new Rejected(roqError(e));
        }
    }

    /** {@code {#img src=... preset=... glob=...}}: records the source value, renders nothing. */
    private final class Recorder implements SectionHelperFactory<SectionHelper> {

        @Override
        public List<String> getDefaultAliases() {
            return List.of("img");
        }

        @Override
        public ParametersInfo getParameters() {
            return ParametersInfo.builder().addParameter("src").checkNumberOfParams(false).build();
        }

        @Override
        public Scope initializeBlock(Scope outerScope, BlockInfo block) {
            block.getParameters().forEach(block::addExpression);
            return outerScope;
        }

        @Override
        public SectionHelper initialize(SectionInitContext context) {
            Expression src = context.getExpression("src");
            String preset = literal(context.getExpression("preset"), "default");
            boolean glob = Boolean.parseBoolean(literal(context.getExpression("glob"), "false"));
            return ctx -> ctx.evaluate(src).thenCompose(value -> {
                recorded.add(new Recorded(value, src.toOriginalString(), preset, glob, src.getOrigin()));
                return ResultNode.NOOP;
            });
        }
    }

    /** {@code img:path(src, preset)}, {@code img:tag}, {@code img:url}: records the source value. */
    private CompletionStage<Object> recordNamespace(EvalContext ctx) {
        List<Expression> params = ctx.getParams();
        if (params.isEmpty()) {
            return CompletedStage.of(Results.NotFound.from(ctx));
        }
        Expression src = params.get(0);
        String preset = literal(params.size() > 1 ? params.get(1) : null, "default");
        return ctx.evaluate(src).thenApply(value -> {
            recorded.add(new Recorded(value, src.toOriginalString(), preset, false, src.getOrigin()));
            return Results.NotFound.EMPTY;
        });
    }

    private static String literal(Expression expression, String defaultValue) {
        return expression != null && expression.isLiteral() ? String.valueOf(expression.getLiteral()) : defaultValue;
    }

    /**
     * A {@code @TemplateExtension} static method of the application, called by reflection with the priority Qute
     * gives its generated resolver: the property name, the base and the evaluated parameters are matched as Qute
     * does. Varargs methods are not matched.
     */
    private static ValueResolver extensionMethod(TemplateExtensionMethodBuildItem extension) {
        // Quarkus' own extension methods are package-private, their generated resolvers share the package
        Method method = Arrays
                .stream(load(extension.getMethod().declaringClass().name().toString()).getDeclaredMethods())
                .filter(m -> m.getName().equals(extension.getMethod().name())
                        && Arrays.equals(Arrays.stream(m.getParameterTypes()).map(Class::getName).toArray(),
                                extension.getParams().parameterTypesAsStringArray()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No such extension method: " + extension.getMethod()));
        method.setAccessible(true);
        Class<?> base = load(extension.getMatchType().name().toString());
        // a regex, else a list of names, else a name ("*" for any): the order Qute matches in
        String regex = extension.getMatchRegex();
        Predicate<String> named = regex != null && !regex.isEmpty() ? Pattern.compile(regex).asMatchPredicate()
                : !extension.getMatchNames().isEmpty() ? extension.getMatchNames()::contains
                        : extension.getMatchName().equals("*") ? name -> true : extension.getMatchName()::equals;
        return new ValueResolver() {
            @Override
            public int getPriority() {
                return extension.getPriority();
            }

            @Override
            public boolean appliesTo(EvalContext ctx) {
                return named.test(ctx.getName()) && !method.isVarArgs() && base.isInstance(ctx.getBase())
                        && extension.getParams().evaluated().size() == ctx.getParams().size();
            }

            @Override
            public CompletionStage<Object> resolve(EvalContext ctx) {
                return evaluateParams(ctx).thenApply(values -> {
                    Object[] args = new Object[extension.getParams().size()];
                    Iterator<Object> evaluated = values.iterator();
                    for (Param param : extension.getParams()) {
                        // the kind enum is not public: its name is
                        args[param.position] = switch (String.valueOf(param.kind)) {
                            case "BASE" -> ctx.getBase();
                            case "NAME" -> ctx.getName();
                            case "ATTR" -> ctx.getAttribute(param.name);
                            default -> evaluated.next();
                        };
                    }
                    try {
                        return method.invoke(null, args);
                    } catch (InvocationTargetException e) {
                        throw new IllegalStateException(e.getCause());
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException(e);
                    }
                });
            }
        };
    }

    private static CompletionStage<List<Object>> evaluateParams(EvalContext ctx) {
        CompletionStage<List<Object>> values = CompletedStage.of(new ArrayList<>());
        for (Expression param : ctx.getParams()) {
            values = values.thenCompose(list -> ctx.evaluate(param).thenApply(value -> {
                list.add(value);
                return list;
            }));
        }
        return values;
    }

    private static Class<?> load(String name) {
        try {
            return Class.forName(name, true, Thread.currentThread().getContextClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String tagName(TemplatePathBuildItem template) {
        if (!template.isTag()) {
            return null;
        }
        String name = template.getPath().substring("tags/".length());
        return name.contains(".") ? name.substring(0, name.indexOf('.')) : name;
    }

    /** The application's templates by id, with or without a suffix, as Quarkus locates them. */
    private static TemplateLocator locator(QuteConfig quteConfig, List<TemplatePathBuildItem> templates) {
        return id -> templates.stream()
                .filter(t -> t.getPath().equals(id)
                        || quteConfig.suffixes().stream().anyMatch(suffix -> t.getPath().equals(id + "." + suffix)))
                .findFirst()
                .map(t -> (TemplateLocator.TemplateLocation) new TemplateLocator.TemplateLocation() {
                    @Override
                    public Reader read() {
                        return new StringReader(t.getContent());
                    }

                    @Override
                    public Optional<Variant> getVariant() {
                        return Optional.empty();
                    }
                });
    }

    /** The data files by name, as {@code cdi:name} finds them at runtime; anything else is not found. */
    private static NamespaceResolver dataNamespace(String namespace, Map<String, Object> data) {
        return NamespaceResolver.builder(namespace)
                .resolve(ctx -> data.containsKey(ctx.getName()) ? data.get(ctx.getName()) : Results.NotFound.from(ctx))
                .build();
    }

    /**
     * Qute's reflection resolver wraps whatever a getter throws, so the Roq error is looked for down the chain;
     * anything else becomes one.
     */
    private static RoqException roqError(RuntimeException e) {
        Throwable root = e;
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof RoqException roq) {
                return roq;
            }
            root = cause;
        }
        return new RoqImageException(RoqException.builder("Image expression evaluation failed")
                .detail(String.valueOf(root.getMessage())).cause(e));
    }
}
