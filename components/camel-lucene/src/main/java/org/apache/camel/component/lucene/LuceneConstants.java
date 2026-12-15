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

import org.apache.camel.spi.Metadata;

public final class LuceneConstants {

    /**
     * The query that the query operation runs against the index, in the syntax of the Lucene classic QueryParser:
     * terms, phrases in quotes, wildcards, boolean operators and field:term. A term without a field searches the
     * contents field, and the query text is analyzed with the analyzer of the endpoint. Required by the query
     * operation.
     */
    @Metadata(description = "The query that the query operation runs against the index, in the syntax of the Lucene"
                            + " classic QueryParser: terms, phrases in quotes, wildcards, boolean operators and"
                            + " field:term. A term without a field searches the contents field, and the query text is"
                            + " analyzed with the analyzer of the endpoint. Required by the query operation.",
              javaType = "String")
    public static final String HEADER_QUERY = "CamelLuceneQuery";
    /**
     * Set to true to include the Lucene Document of each hit, with all its stored fields, in the result of the query
     * operation (the document of each Hit). Without it, a Hit holds only the score, the document number and the
     * contents field.
     */
    @Metadata(description = "Set to true to include the Lucene Document of each hit, with all its stored fields, in"
                            + " the result of the query operation (the document of each Hit). Without it, a Hit holds only"
                            + " the score, the document number and the contents field.",
              javaType = "String")
    public static final String HEADER_RETURN_LUCENE_DOCS = "CamelLuceneReturnLuceneDocs";

    private LuceneConstants() {
    }
}
