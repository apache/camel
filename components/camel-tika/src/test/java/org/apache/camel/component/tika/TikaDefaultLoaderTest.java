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
package org.apache.camel.component.tika;

import java.nio.file.Path;

import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.tika.config.loader.TikaLoader;
import org.apache.tika.parser.ParseContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Loading the default Tika loader reads the models of the encoding detectors, which takes about half a second, so the
 * endpoints without their own loader share the one of the component instead of loading it each.
 */
class TikaDefaultLoaderTest extends CamelTestSupport {

    private static final TikaLoader CUSTOM_LOADER = loadEmptyConfig();

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("customLoader", CUSTOM_LOADER);
    }

    @Test
    void endpointsWithoutLoaderShareTheDefaultLoaderOfTheComponent() throws Exception {
        TikaLoader parse = loaderOf("tika:parse");
        TikaLoader parseHtml = loaderOf("tika:parse?tikaParseOutputFormat=html");
        TikaLoader detect = loaderOf("tika:detect");

        assertThat(parse).isSameAs(context.getComponent("tika", TikaComponent.class).getOrCreateDefaultTikaLoader());
        assertThat(parseHtml).isSameAs(parse);
        assertThat(detect).isSameAs(parse);
    }

    @Test
    void endpointsWithTheirOwnLoaderDoNotUseTheDefaultLoader() throws Exception {
        TikaLoader defaultLoader = loaderOf("tika:parse");

        TikaLoader fromConfigFile = loaderOf("tika:parse?tikaConfigFile=src/test/resources/tika-empty.json");
        assertThat(fromConfigFile).isNotSameAs(defaultLoader);
        assertThat(fromConfigFile.loadAutoDetectParser().getSupportedTypes(new ParseContext())).isEmpty();

        assertThat(loaderOf("tika:parse?tikaLoader=#customLoader")).isSameAs(CUSTOM_LOADER);
    }

    private TikaLoader loaderOf(String uri) throws Exception {
        TikaProducer producer = (TikaProducer) context.getEndpoint(uri).createProducer();
        return producer.getTikaLoader();
    }

    private static TikaLoader loadEmptyConfig() {
        try {
            return TikaLoader.load(Path.of("src/test/resources/tika-empty.json"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
