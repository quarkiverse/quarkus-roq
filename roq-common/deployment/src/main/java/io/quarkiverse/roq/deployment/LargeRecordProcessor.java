package io.quarkiverse.roq.deployment;

import java.util.List;

import io.quarkiverse.roq.deployment.items.LargeRecordBuildItem;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;

class LargeRecordProcessor {

    @BuildStep
    void processRecordableResources(
            List<LargeRecordBuildItem> items,
            BuildProducer<GeneratedResourceBuildItem> generatedResourceProducer) {
        for (LargeRecordBuildItem item : items) {
            generatedResourceProducer.produce(new GeneratedResourceBuildItem(item.resourcePath(), item.data()));
        }
    }
}
