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
package org.apache.camel.component.langchain4j.chunker;

import java.util.Map;

import dev.langchain4j.data.document.DocumentParser;
import org.apache.camel.CamelContext;
import org.apache.camel.support.EndpointHelper;

/**
 * The LangChain4j document parsers that the chunker knows by name. LangChain4j has no lookup of a parser by name (only
 * its Tika module registers a factory with the ServiceLoader), so the names are Camel's: each maps to the parser class
 * and to the Maven module it is in, which the application adds. The class is loaded only when the name is used.
 */
final class DocumentParsers {

    record Known(String className, String artifact) {
    }

    static final Map<String, Known> KNOWN = Map.of(
            "apache-pdfbox", new Known(
                    "dev.langchain4j.data.document.parser.apache.pdfbox.ApachePdfBoxDocumentParser",
                    "dev.langchain4j:langchain4j-document-parser-apache-pdfbox"),
            "apache-poi", new Known(
                    "dev.langchain4j.data.document.parser.apache.poi.ApachePoiDocumentParser",
                    "dev.langchain4j:langchain4j-document-parser-apache-poi"),
            "apache-tika", new Known(
                    "dev.langchain4j.data.document.parser.apache.tika.ApacheTikaDocumentParser",
                    "dev.langchain4j:langchain4j-document-parser-apache-tika"));

    private DocumentParsers() {
    }

    /**
     * The parser of the parser option: a name, or a reference (#name, #bean:name, #type:, #class:) to a DocumentParser;
     * null without one.
     */
    static DocumentParser resolve(CamelContext camelContext, String parser) {
        if (parser == null || parser.isBlank()) {
            return null;
        }
        if (parser.startsWith("#")) {
            DocumentParser bean
                    = EndpointHelper.resolveReferenceParameter(camelContext, parser, DocumentParser.class, true);
            if (bean == null) {
                throw new IllegalArgumentException(
                        "The parser " + parser + " of the chunker is not a LangChain4j DocumentParser");
            }
            return bean;
        }
        Known known = KNOWN.get(parser);
        if (known == null) {
            throw new IllegalArgumentException(
                    "Unknown parser '" + parser + "' of the chunker: use apache-pdfbox, apache-poi or apache-tika, or a"
                                               + " reference (#name) to a LangChain4j DocumentParser bean");
        }
        Class<?> type = camelContext.getClassResolver().resolveClass(known.className());
        if (type == null) {
            throw new IllegalArgumentException(
                    "The parser '" + parser + "' of the chunker needs the Maven dependency " + known.artifact()
                                               + " (class " + known.className() + " not found)");
        }
        try {
            return (DocumentParser) type.getConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalArgumentException(
                    "Cannot create the parser '" + parser + "' of the chunker (" + known.className() + "): " + e,
                    e);
        }
    }
}
