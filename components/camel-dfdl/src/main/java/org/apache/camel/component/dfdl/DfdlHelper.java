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
package org.apache.camel.component.dfdl;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;

import org.apache.camel.CamelContext;
import org.apache.camel.spi.Resource;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.daffodil.japi.Daffodil;
import org.apache.daffodil.japi.Diagnostic;
import org.apache.daffodil.japi.ProcessorFactory;

/**
 * Compiles a DFDL schema with Apache Daffodil, for the dfdl component and the dfdl data format.
 */
public final class DfdlHelper {

    private DfdlHelper() {
    }

    /**
     * Compiles the DFDL schema and returns the processor factory.
     *
     * @param  camelContext  the camel context
     * @param  schemaUri     the location of the schema
     * @param  rootElement   the name of the root element, or null or empty for the first global element of the schema
     * @param  rootNamespace the namespace of the root element, or null or empty to infer it from the schema (when
     *                       rootElement is set)
     * @param  errorMessage  the start of the message of the IOException thrown when the schema has errors
     * @return               the processor factory, without errors
     * @throws IOException   if the schema is not found, cannot be read, or has errors
     */
    public static ProcessorFactory compileSchema(
            CamelContext camelContext, String schemaUri, String rootElement, String rootNamespace, String errorMessage)
            throws IOException {
        Resource schemaResource = ResourceHelper.resolveMandatoryResource(camelContext, schemaUri);
        if (!schemaResource.exists()) {
            throw new FileNotFoundException("Cannot find DFDL schema: " + schemaUri);
        }
        URI uri = schemaURI(schemaResource, schemaUri);

        ProcessorFactory processorFactory;
        if (ObjectHelper.isNotEmpty(rootElement)) {
            // a null namespace lets Daffodil infer it from the schema, which also selects a root element in no namespace
            String namespace = ObjectHelper.isNotEmpty(rootNamespace) ? rootNamespace : null;
            processorFactory = Daffodil.compiler().compileSource(uri, rootElement, namespace);
        } else {
            processorFactory = Daffodil.compiler().compileSource(uri);
        }
        if (processorFactory.isError()) {
            StringBuilder buf = new StringBuilder(errorMessage).append(": [");
            for (Diagnostic d : processorFactory.getDiagnostics()) {
                buf.append(d.getMessage()).append("; ");
            }
            buf.append("]");
            throw new IOException(buf.toString());
        }
        return processorFactory;
    }

    private static URI schemaURI(Resource schemaResource, String schemaUri) throws IOException {
        // Daffodil reads the schema (and the schemas it includes or imports) from a URL, so the resource must have one:
        // in-memory resources (such as ref:, mem: or base64:) have none
        URI uri;
        try {
            uri = schemaResource.getURI();
            if (uri != null) {
                uri.toURL();
            }
        } catch (IllegalArgumentException | MalformedURLException e) {
            uri = null;
        }
        if (uri == null) {
            throw new IOException(
                    "The DFDL schema " + schemaUri
                                  + " must be loaded from the classpath, the file system or a URL, as Apache Daffodil"
                                  + " reads it by URL; resources without a URL, such as ref:, mem: or base64:, are not"
                                  + " supported");
        }
        return uri;
    }
}
