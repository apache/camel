/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.dsl.yaml;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.Exchange;
import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.camel.model.RouteConfigurationDefinition;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.support.RouteWatcherReloadStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28101: a route configuration that was removed from a file, or whose file was deleted, is removed from the model
 * when the routes are reloaded, so the routes created afterwards no longer use it.
 */
class RouteReloadRouteConfigurationTest extends YamlTestSupport {

    /** Subclass to expose protected lifecycle methods for testing without a live file watcher. */
    static class TestableStrategy extends RouteWatcherReloadStrategy {
        TestableStrategy(String dir) {
            super(dir);
        }

        @Override
        public void doStart() throws Exception {
            super.doStart();
        }

        @Override
        public void doStop() throws Exception {
            super.doStop();
        }
    }

    @TempDir
    Path dir;

    private Path cfg;
    private Path routes;
    private TestableStrategy strategy;

    @Override
    public void doSetup() throws Exception {
        cfg = dir.resolve("cfg.camel.yaml");
        routes = dir.resolve("routes.camel.yaml");
        Files.writeString(cfg, configuration(null, "global") + configuration("other", "other"));
        Files.writeString(routes, """
                - route:
                    id: r1
                    from:
                      uri: direct:r1
                      steps:
                        - throwException:
                            exceptionType: java.lang.IllegalArgumentException
                            message: Forced
                - route:
                    id: r2
                    routeConfigurationId: other
                    from:
                      uri: direct:r2
                      steps:
                        - throwException:
                            exceptionType: java.lang.IllegalArgumentException
                            message: Forced
                """);
        context.start();
        loadRoutes(ResourceHelper.resolveResource(context, "file:" + cfg),
                ResourceHelper.resolveResource(context, "file:" + routes));
        assertThat(send("direct:r1")).isEqualTo("global");
        assertThat(send("direct:r2")).isEqualTo("other");

        strategy = new TestableStrategy(dir.toString());
        strategy.setCamelContext(context);
        strategy.setPattern("*.yaml");
        // the strategy is not started (no file watcher in the test): its reload callback is driven by hand
        strategy.doStart();
    }

    @Override
    public void doCleanup() throws Exception {
        if (strategy != null) {
            strategy.doStop();
        }
    }

    @Test
    void reloadOfTheSameFileKeepsItsConfigurationsOnce() throws Exception {
        reload(cfg);

        assertThat(strategy.getFailedCounter()).isZero();
        assertThat(configurationIds()).containsExactlyInAnyOrder(null, "other");
        assertThat(send("direct:r1")).isEqualTo("global");
        assertThat(send("direct:r2")).isEqualTo("other");
    }

    @Test
    void configurationRemovedFromFile() throws Exception {
        Files.writeString(cfg, configuration("other", "other"));
        reload(cfg);

        assertThat(strategy.getFailedCounter()).isZero();
        assertThat(configurationIds()).containsExactly("other");
        // the routes are created again (removeAllRoutes=true), without the global configuration
        assertThat(send("direct:r1")).isEqualTo("FAILED");
        assertThat(send("direct:r2")).isEqualTo("other");
    }

    @Test
    void configurationFileDeleted() throws Exception {
        Files.delete(cfg);
        reload(cfg);

        assertThat(strategy.getFailedCounter()).isZero();
        assertThat(configurationIds()).isEmpty();
        assertThat(send("direct:r1")).isEqualTo("FAILED");
        assertThat(send("direct:r2")).isEqualTo("FAILED");
    }

    @Test
    void configurationRemovedFromFileWithoutRemoveAllRoutes() throws Exception {
        strategy.setRemoveAllRoutes(false);
        Files.writeString(cfg, configuration("other", "other"));
        reload(cfg);

        assertThat(strategy.getFailedCounter()).isZero();
        assertThat(configurationIds()).containsExactly("other");
        // the running routes are not created again, so they keep the configuration they were created with
        assertThat(send("direct:r1")).isEqualTo("global");

        // until their file is reloaded
        reload(routes);
        assertThat(send("direct:r1")).isEqualTo("FAILED");
        assertThat(send("direct:r2")).isEqualTo("other");
    }

    @Test
    void configurationFileDeletedWithoutRemoveAllRoutes() throws Exception {
        strategy.setRemoveAllRoutes(false);
        Files.delete(cfg);
        reload(cfg);

        assertThat(strategy.getFailedCounter()).isZero();
        assertThat(configurationIds()).isEmpty();

        reload(routes);
        assertThat(send("direct:r1")).isEqualTo("FAILED");
        assertThat(send("direct:r2")).isEqualTo("FAILED");
    }

    private void reload(Path file) throws Exception {
        strategy.getResourceReload().onReload(file.toString(), ResourceHelper.resolveResource(context, "file:" + file));
    }

    private String[] configurationIds() {
        return context.getRouteConfigurationDefinitions().stream().map(RouteConfigurationDefinition::getId)
                .toArray(String[]::new);
    }

    /**
     * @return the body set by the onException that handled the exchange, or FAILED when it was not handled
     */
    private String send(String uri) {
        Exchange out = context.createProducerTemplate().request(uri, e -> e.getMessage().setBody("Hello"));
        return out.isFailed() ? "FAILED" : out.getMessage().getBody(String.class);
    }

    private static String configuration(String id, String body) {
        return """
                - routeConfiguration:
                    %s
                    onException:
                      - onException:
                          exception:
                            - java.lang.IllegalArgumentException
                          handled:
                            constant: "true"
                          steps:
                            - setBody:
                                constant: "%s"
                """.formatted(id != null ? "id: " + id : "description: global", body);
    }
}
