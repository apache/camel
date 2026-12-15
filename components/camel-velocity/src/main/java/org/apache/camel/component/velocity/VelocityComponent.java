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
package org.apache.camel.component.velocity;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ResourceHelper;
import org.apache.velocity.app.VelocityEngine;

@Component("velocity")
public class VelocityComponent extends DefaultComponent {

    @Metadata(defaultValue = "true", description = "Sets whether to use resource content cache or not")
    private boolean contentCache = true;
    @Metadata(description = "Whether the producer reads the CamelVelocityResourceUri, CamelVelocityTemplate,"
                            + " CamelVelocityContext and CamelVelocitySupplementalContext headers. If false, the producer"
                            + " ignores all four headers. Enable it only when the route sets these headers, not a message"
                            + " sender.")
    private boolean allowTemplateFromHeader;
    @Metadata(description = "Sets whether the context map should allow access to all details. By default only the "
                            + "message body and headers can be accessed. This option can be enabled for full access "
                            + "to the current Exchange and CamelContext. Doing so imposes a potential security risk as "
                            + "this opens access to the full power of CamelContext API.")
    private boolean allowContextMapAll;
    @Metadata(label = "advanced", autowired = true,
              description = "To use a custom org.apache.velocity.app.VelocityEngine for all endpoints of the component. If not"
                            + " set, each endpoint creates its own engine, which loads the templates that a template includes"
                            + " with #parse or #include from the file system and the classpath, and applies the loaderCache and"
                            + " propertiesFile options.")
    private VelocityEngine velocityEngine;

    public VelocityComponent() {
    }

    public VelocityEngine getVelocityEngine() {
        return velocityEngine;
    }

    /**
     * To use a custom org.apache.velocity.app.VelocityEngine for all endpoints of the component. If not set, each
     * endpoint creates its own engine, which loads the templates that a template includes with #parse or #include from
     * the file system and the classpath, and applies the loaderCache and propertiesFile options.
     */
    public void setVelocityEngine(VelocityEngine velocityEngine) {
        this.velocityEngine = velocityEngine;
    }

    public boolean isContentCache() {
        return contentCache;
    }

    /**
     * Sets whether to use resource content cache or not
     */
    public void setContentCache(boolean contentCache) {
        this.contentCache = contentCache;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the producer reads the CamelVelocityResourceUri, CamelVelocityTemplate, CamelVelocityContext and
     * CamelVelocitySupplementalContext headers. If false, the producer ignores all four headers. Enable it only when
     * the route sets these headers, not a message sender.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public boolean isAllowContextMapAll() {
        return allowContextMapAll;
    }

    /**
     * Sets whether the context map should allow access to all details. By default only the message body and headers can
     * be accessed. This option can be enabled for full access to the current Exchange and CamelContext. Doing so
     * imposes a potential security risk as this opens access to the full power of CamelContext API.
     */
    public void setAllowContextMapAll(boolean allowContextMapAll) {
        this.allowContextMapAll = allowContextMapAll;
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        boolean cache = getAndRemoveParameter(parameters, "contentCache", Boolean.class, contentCache);

        VelocityEndpoint answer = new VelocityEndpoint(uri, this, remaining);
        answer.setContentCache(cache);
        answer.setVelocityEngine(velocityEngine);
        answer.setAllowTemplateFromHeader(allowTemplateFromHeader);
        answer.setAllowContextMapAll(allowContextMapAll);

        setProperties(answer, parameters);

        // if its a http resource then append any remaining parameters and update the resource uri
        if (ResourceHelper.isHttpUri(remaining)) {
            remaining = ResourceHelper.appendParameters(remaining, parameters);
            answer.setResourceUri(remaining);
        }

        return answer;
    }
}
