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
package org.apache.camel.component.scp;

import java.net.URI;
import java.util.Map;

import com.jcraft.jsch.Logger;
import org.apache.camel.CamelContext;
import org.apache.camel.component.file.GenericFileEndpoint;
import org.apache.camel.component.file.remote.RemoteFileComponent;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.util.StringHelper;

/**
 * Component providing secure messaging using JSch
 */
@Component("scp")
public class ScpComponent extends RemoteFileComponent<ScpFile> {

    @Metadata(label = "advanced",
              description = "Whether to log the INFO messages of JSch at INFO level. JSch logs much at INFO level, so by"
                            + " default the component logs these messages at DEBUG level. The component passes the JSch log"
                            + " messages, with the [JSCH] prefix, to its own logger.")
    private boolean verboseLogging;
    private Logger jschLogger;

    public ScpComponent() {
    }

    public ScpComponent(CamelContext context) {
        super(context);
    }

    @Override
    protected GenericFileEndpoint<ScpFile> buildFileEndpoint(String uri, String remaining, Map<String, Object> parameters)
            throws Exception {
        String tmp = StringHelper.before(uri, "?", uri);
        return new ScpEndpoint(uri, this, new ScpConfiguration(new URI(tmp)));
    }

    @Override
    protected void afterPropertiesSet(GenericFileEndpoint<ScpFile> endpoint) throws Exception {
        // noop
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        initJsch();
    }

    public boolean isVerboseLogging() {
        return verboseLogging;
    }

    /**
     * Whether to log the INFO messages of JSch at INFO level. JSch logs much at INFO level, so by default the component
     * logs these messages at DEBUG level. The component passes the JSch log messages, with the [JSCH] prefix, to its
     * own logger.
     */
    public void setVerboseLogging(boolean verboseLogging) {
        this.verboseLogging = verboseLogging;
    }

    /**
     * Returns the logger set on the JSch instance of each session created by this component's endpoints, or null when
     * {@link #initJsch()} has not created one (the sessions then log with the static JSch logger).
     */
    Logger getJschLogger() {
        return jschLogger;
    }

    protected void initJsch() {
        // StrictHostKeyChecking is applied per session from ScpConfiguration in ScpOperations.createSession();
        // a global JSch.setConfig("StrictHostKeyChecking", ...) here would always be overridden by that per-session
        // value, so it is intentionally not set to avoid a misleading (and contradictory) global default.
        // The logger is set on the JSch instance of each session (JSch.setInstanceLogger), not with the static
        // JSch.setLogger, which would apply to every user of JSch in the JVM.
        jschLogger = new Logger() {
            @Override
            public boolean isEnabled(int level) {
                return level == FATAL || level == ERROR ? ScpComponent.this.log.isErrorEnabled()
                        : level == WARN ? ScpComponent.this.log.isWarnEnabled()
                        : level == INFO ? ScpComponent.this.log.isInfoEnabled() : ScpComponent.this.log.isDebugEnabled();
            }

            @Override
            public void log(int level, String message) {
                if (level == FATAL || level == ERROR) {
                    ScpComponent.this.log.error("[JSCH] {}", message);
                } else if (level == WARN) {
                    ScpComponent.this.log.warn("[JSCH] {}", message);
                } else if (level == INFO) {
                    // JSCH is verbose at INFO logging so allow to turn the noise down and log at DEBUG by default
                    if (isVerboseLogging()) {
                        ScpComponent.this.log.info("[JSCH] {}", message);
                    } else {
                        ScpComponent.this.log.debug("[JSCH] {}", message);
                    }
                } else {
                    ScpComponent.this.log.debug("[JSCH] {}", message);
                }
            }
        };
    }

}
