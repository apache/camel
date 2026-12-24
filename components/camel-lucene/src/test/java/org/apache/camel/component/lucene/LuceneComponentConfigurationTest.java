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
package org.apache.camel.component.lucene;

import java.io.File;

import org.apache.camel.Exchange;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.processor.lucene.support.Hits;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.core.WhitespaceAnalyzer;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The component configuration is the default of the endpoint options, the default index directory and the check of
 * maxHits.
 */
class LuceneComponentConfigurationTest extends CamelTestSupport {

    @TempDir
    static File indexDir;
    @TempDir
    static File otherDir;

    @BeforeAll
    static void createIndex() throws Exception {
        try (FSDirectory dir = FSDirectory.open(indexDir.toPath());
             IndexWriter writer = new IndexWriter(dir, new IndexWriterConfig(new StandardAnalyzer()))) {
            for (int i = 0; i < 10; i++) {
                Document doc = new Document();
                doc.add(new TextField("contents", "gamma document " + i, Field.Store.YES));
                writer.addDocument(doc);
            }
            writer.commit();
        }
    }

    @Test
    void endpointUsesTheComponentConfiguration() {
        Analyzer analyzer = new StandardAnalyzer();
        LuceneConfiguration config = context.getComponent("lucene", LuceneComponent.class).getConfig();
        config.setIndexDir(indexDir);
        config.setAnalyzer(analyzer);
        config.setMaxHits(3);

        LuceneEndpoint endpoint = context.getEndpoint("lucene:fromComponent:query", LuceneEndpoint.class);
        assertEquals(indexDir, endpoint.getConfig().getIndexDir());
        assertSame(analyzer, endpoint.getConfig().getAnalyzer());
        assertEquals(3, endpoint.getConfig().getMaxHits());

        Exchange out = template.send("lucene:fromComponent:query",
                e -> e.getIn().setHeader(LuceneConstants.HEADER_QUERY, "gamma"));
        assertNull(out.getException());
        assertEquals(3, out.getMessage().getBody(Hits.class).getNumberOfHits());
    }

    @Test
    void endpointUriOverridesTheComponentConfiguration() {
        context.getRegistry().bind("otherDir", otherDir);
        context.getRegistry().bind("whitespace", new WhitespaceAnalyzer());
        LuceneConfiguration config = context.getComponent("lucene", LuceneComponent.class).getConfig();
        config.setIndexDir(indexDir);
        config.setAnalyzer(new StandardAnalyzer());
        config.setMaxHits(3);

        LuceneEndpoint endpoint = context.getEndpoint(
                "lucene:fromUri:query?indexDir=#otherDir&analyzer=#whitespace&maxHits=7", LuceneEndpoint.class);
        assertEquals(otherDir, endpoint.getConfig().getIndexDir());
        assertInstanceOf(WhitespaceAnalyzer.class, endpoint.getConfig().getAnalyzer());
        assertEquals(7, endpoint.getConfig().getMaxHits());
        // the component configuration is not changed by the endpoint
        assertEquals(indexDir, config.getIndexDir());
        assertEquals(3, config.getMaxHits());
    }

    @Test
    void defaults() {
        LuceneEndpoint endpoint = context.getEndpoint("lucene:defaults:query", LuceneEndpoint.class);
        assertEquals(new File("indexDirectory"), endpoint.getConfig().getIndexDir());
        assertInstanceOf(StandardAnalyzer.class, endpoint.getConfig().getAnalyzer());
        assertEquals(10, endpoint.getConfig().getMaxHits());
        assertNull(endpoint.getConfig().getSrcDir());
    }

    @Test
    void queryWithMaxHitsZeroFailsToStart() {
        context.getRegistry().bind("indexDir", indexDir);
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("lucene:badHits:query?indexDir=#indexDir&maxHits=0"));
        assertTrue(e.getMessage().contains("maxHits"), e.getMessage());
    }

    @Test
    void insertWithMaxHitsZeroStarts() {
        context.getRegistry().bind("otherDir", otherDir);
        assertNotNull(context.getEndpoint("lucene:insertHits:insert?indexDir=#otherDir&maxHits=0"));
    }

    @Test
    void missingQueryHeaderNamesTheHeader() {
        context.getRegistry().bind("indexDir", indexDir);
        Exchange out = template.send("lucene:noHeader:query?indexDir=#indexDir", e -> e.getIn().setBody("gamma"));
        assertNotNull(out.getException());
        assertTrue(out.getException().getMessage().contains(LuceneConstants.HEADER_QUERY),
                out.getException().getMessage());
    }
}
