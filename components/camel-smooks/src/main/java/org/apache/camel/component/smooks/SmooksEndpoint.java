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
package org.apache.camel.component.smooks;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.service.ServiceHelper;

/**
 * Transform, route and bind XML and non-XML data, such as EDI, CSV, JSON and YAML, with Smooks.
 */
@UriEndpoint(firstVersion = "4.7.0", scheme = "smooks", title = "Smooks", syntax = "smooks:smooksConfig",
             producerOnly = true,
             category = { Category.TRANSFORMATION }, headersClass = SmooksConstants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  description = "The data the reader of the smooks config reads: XML by default, or EDI, CSV"
                                                + " or JSON with a reader. A Map, a List or a POJO fails"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   description = "What the exports of the smooks config give: the bean a JavaSink export"
                                                 + " extracts (a Map of the beans when it extracts none), or the text of a"
                                                 + " StringSink. Without exports, the input as a stream"))
public class SmooksEndpoint extends DefaultEndpoint {

    @UriPath(description = "The Smooks configuration file. It is loaded from the classpath by default; use the file: or"
                           + " http: prefix to load it from the file system or a URL. The file is loaded once, when the"
                           + " endpoint starts.")
    @Metadata(required = true, supportFileReference = true)
    private String smooksConfig;
    @UriParam(description = "The file to write the Smooks HTML execution report to, for diagnosing a transformation."
                            + " Each message overwrites the file, and missing parent directories are created. If the file"
                            + " cannot be created, a warning is logged and the message is processed without a report."
                            + " Generating the report is slow: do not set it in production.")
    private String reportPath;
    @UriParam(description = "Whether to use the Smooks ExecutionContext of the "
                            + SmooksConstants.SMOOKS_EXECUTION_CONTEXT
                            + " header, when the message has one, instead of creating a new ExecutionContext for the"
                            + " message.",
              label = "advanced",
              defaultValue = "false")
    private Boolean allowExecutionContextFromHeader = false;
    @UriParam(description = "Whether to allow the XML reader used by Smooks to resolve external XML entities (external"
                            + " general and parameter entities) when parsing XML input. This is disabled by default so"
                            + " that external entities in the message body are not resolved; enable it only for trusted"
                            + " legacy configurations that rely on external entity resolution.",
              label = "security", defaultValue = "false", security = "insecure:dev", insecureValue = "true")
    private boolean allowExternalEntities;

    private final SmooksProcessor smooksProcessor;

    public SmooksEndpoint(String endpointUri, Component component, SmooksProcessor processor) {
        super(endpointUri, component);
        this.smooksProcessor = processor;
    }

    @Override
    public Producer createProducer() {
        return new SmooksProducer(this, smooksProcessor);
    }

    @Override
    public Consumer createConsumer(Processor processor) {
        throw new IllegalArgumentException("Consumer is not supported");
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        smooksProcessor.setLazyStart(isLazyStartProducer());
        ServiceHelper.startService(smooksProcessor);
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        ServiceHelper.stopService(smooksProcessor);
    }

    public String getSmooksConfig() {
        return smooksConfig;
    }

    /**
     * The Smooks configuration file. It is loaded from the classpath by default; use the file: or http: prefix to load
     * it from the file system or a URL. The file is loaded once, when the endpoint starts.
     */
    public void setSmooksConfig(String smooksConfig) {
        this.smooksConfig = smooksConfig;
    }

    public String getReportPath() {
        return reportPath;
    }

    /**
     * The file to write the Smooks HTML execution report to, for diagnosing a transformation. Each message overwrites
     * the file, and missing parent directories are created. If the file cannot be created, a warning is logged and the
     * message is processed without a report. Generating the report is slow: do not set it in production.
     */
    public void setReportPath(String reportPath) {
        this.reportPath = reportPath;
    }

    public Boolean getAllowExecutionContextFromHeader() {
        return allowExecutionContextFromHeader;
    }

    /**
     * Whether to use the Smooks ExecutionContext of the CamelSmooksExecutionContext header, when the message has one,
     * instead of creating a new ExecutionContext for the message.
     */
    public void setAllowExecutionContextFromHeader(Boolean allowExecutionContextFromHeader) {
        this.allowExecutionContextFromHeader = allowExecutionContextFromHeader;
    }

    public boolean isAllowExternalEntities() {
        return allowExternalEntities;
    }

    /**
     * Whether to allow the XML reader used by Smooks to resolve external XML entities (external general and parameter
     * entities) when parsing XML input. This is disabled by default so that external entities in the message body are
     * not resolved; enable it only for trusted legacy configurations that rely on external entity resolution.
     */
    public void setAllowExternalEntities(boolean allowExternalEntities) {
        this.allowExternalEntities = allowExternalEntities;
    }
}
