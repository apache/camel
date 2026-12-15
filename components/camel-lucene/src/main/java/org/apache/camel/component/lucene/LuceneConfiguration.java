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
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.standard.StandardAnalyzer;

@UriParams
public class LuceneConfiguration implements Cloneable {
    private transient URI uri;
    private transient String authority;

    @UriPath(description = "A name of your choice for the endpoint. Lucene runs embedded, so this is not a server"
                           + " address: the index is located by indexDir.")
    @Metadata(required = true)
    private String host;
    @UriPath(description = "The operation: insert adds the message to the index as a Lucene document, query searches the"
                           + " index with the query in the CamelLuceneQuery header.")
    @Metadata(required = true)
    private LuceneOperation operation;
    @UriParam(description = "A directory of files that the insert operation adds to the index when the endpoint is"
                            + " created. Each file, also in subdirectories, is indexed as one Lucene document with the"
                            + " file text in the contents field and the file path in the path field; the document of a"
                            + " path that is already in the index is replaced. Not used by the query operation. Refer to a"
                            + " java.io.File bean in the registry, such as #mySourceDir: a plain path is looked up as a"
                            + " bean name." + " Set it on the endpoint: a value set on the component is not used.")
    private File srcDir;
    @UriParam(description = "The file system directory of the Lucene index: insert writes the index there (the"
                            + " directory is created when missing) and query searches the index there. Refer to a"
                            + " java.io.File bean in the registry, such as #myIndexDir: a plain path is looked up as a"
                            + " bean name. When not set, the relative path file:/indexDirectory is used, that is a"
                            + " directory named file: in the current working directory."
                            + " Set it on the endpoint: a value set on the component is not used.")
    private File indexDir;
    @UriParam(description = "The Lucene Analyzer that breaks text into terms: insert uses it to analyze the fields of"
                            + " the documents it adds, and query uses it to analyze the query text, so use the same"
                            + " analyzer for both. Refer to an org.apache.lucene.analysis.Analyzer bean in the registry,"
                            + " such as #myAnalyzer. When not set, the Lucene StandardAnalyzer is used."
                            + " Set it on the endpoint: a value set on the component is not used.")
    private Analyzer analyzer;
    @UriParam(description = "The maximum number of hits that the query operation returns, the documents with the"
                            + " highest score first. Must be greater than 0, otherwise each query fails. When not set, 10"
                            + " hits are returned. Not used by the insert operation."
                            + " Set it on the endpoint: a value set on the component is not used.")
    private int maxHits;

    public LuceneConfiguration() {
    }

    public LuceneConfiguration(URI uri) {
        this.uri = uri;
    }

    /**
     * Returns a copy of this configuration
     */
    public LuceneConfiguration copy() {
        try {
            return (LuceneConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    public void parseURI(URI uri, Map<String, Object> parameters, LuceneComponent component) throws Exception {
        String protocol = uri.getScheme();

        if (!protocol.equalsIgnoreCase("lucene")) {
            throw new IllegalArgumentException("Unrecognized Lucene protocol: " + protocol + " for uri: " + uri);
        }
        this.uri = uri;
        this.authority = uri.getAuthority();
        if (!isValidAuthority()) {
            throw new URISyntaxException(
                    uri.toASCIIString(),
                    "Incorrect URI syntax and/or Operation specified for the Lucene endpoint."
                                         + " Please specify the syntax as \"lucene:[Endpoint Name]:[Operation]?[Query]\"");
        }
        setHost(retrieveTokenFromAuthority("hostname"));

        String op = retrieveTokenFromAuthority("operation");
        if (op != null) {
            op = op.toLowerCase();
        }
        setOperation(LuceneOperation.valueOf(op));

        srcDir = component.resolveAndRemoveReferenceParameter(
                parameters, "srcDir", File.class, null);
        indexDir = component.resolveAndRemoveReferenceParameter(
                parameters, "indexDir", File.class, new File("file:///./indexDirectory"));
        analyzer = component.resolveAndRemoveReferenceParameter(
                parameters, "analyzer", Analyzer.class, new StandardAnalyzer());

        setMaxHits(component.getAndRemoveParameter(parameters, "maxHits", Integer.class, 10));
    }

    private boolean isValidAuthority() {
        if (!authority.contains(":") || authority.split(":")[0] == null || insertOrQueryCheck()) {
            return false;
        }
        return true;

    }

    private boolean insertOrQueryCheck() {
        return !authority.split(":")[1].equalsIgnoreCase("insert")
                && !authority.split(":")[1].equalsIgnoreCase("query");
    }

    private String retrieveTokenFromAuthority(String token) {
        String retval;

        if (token.equalsIgnoreCase("hostname")) {
            retval = uri.getAuthority().split(":")[0];
        } else {
            retval = uri.getAuthority().split(":")[1];
        }
        return retval;
    }

    public String getHost() {
        return host;
    }

    /**
     * A name of your choice for the endpoint. Lucene runs embedded, so this is not a server address: the index is
     * located by indexDir.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public LuceneOperation getOperation() {
        return operation;
    }

    /**
     * The operation: insert adds the message to the index as a Lucene document, query searches the index with the query
     * in the CamelLuceneQuery header.
     */
    public void setOperation(LuceneOperation operation) {
        this.operation = operation;
    }

    public File getSrcDir() {
        return srcDir;
    }

    /**
     * A directory of files that the insert operation adds to the index when the endpoint is created. Each file, also in
     * subdirectories, is indexed as one Lucene document with the file text in the contents field and the file path in
     * the path field; the document of a path that is already in the index is replaced. Not used by the query operation.
     * Refer to a java.io.File bean in the registry, such as #mySourceDir: a plain path is looked up as a bean name. Set
     * it on the endpoint: a value set on the component is not used.
     */
    public void setSrcDir(File srcDir) {
        this.srcDir = srcDir;
    }

    public File getIndexDir() {
        return indexDir;
    }

    /**
     * The file system directory of the Lucene index: insert writes the index there (the directory is created when
     * missing) and query searches the index there. Refer to a java.io.File bean in the registry, such as #myIndexDir: a
     * plain path is looked up as a bean name. When not set, the relative path file:/indexDirectory is used, that is a
     * directory named file: in the current working directory. Set it on the endpoint: a value set on the component is
     * not used.
     */
    public void setIndexDir(File indexDir) {
        this.indexDir = indexDir;
    }

    public Analyzer getAnalyzer() {
        return analyzer;
    }

    /**
     * The Lucene Analyzer that breaks text into terms: insert uses it to analyze the fields of the documents it adds,
     * and query uses it to analyze the query text, so use the same analyzer for both. Refer to an
     * org.apache.lucene.analysis.Analyzer bean in the registry, such as #myAnalyzer. When not set, the Lucene
     * StandardAnalyzer is used. Set it on the endpoint: a value set on the component is not used.
     */
    public void setAnalyzer(Analyzer analyzer) {
        this.analyzer = analyzer;
    }

    public int getMaxHits() {
        return maxHits;
    }

    /**
     * The maximum number of hits that the query operation returns, the documents with the highest score first. Must be
     * greater than 0, otherwise each query fails. When not set, 10 hits are returned. Not used by the insert operation.
     * Set it on the endpoint: a value set on the component is not used.
     */
    public void setMaxHits(int maxHits) {
        this.maxHits = maxHits;
    }

}
