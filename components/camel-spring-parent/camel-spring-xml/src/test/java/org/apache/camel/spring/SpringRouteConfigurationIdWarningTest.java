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
package org.apache.camel.spring;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.CamelContext;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ClassPathXmlApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

public class SpringRouteConfigurationIdWarningTest {

    @Test
    public void testRouteConfigurationIdThatMatchesNothingIsWarned() {
        // the warning is logged while the Spring context starts the route, so capture it before creating the context;
        // the route id in the XML is unique to this test, so warnings of other tests are not counted
        List<String> warnings = new CopyOnWriteArrayList<>();
        AbstractAppender appender = new AbstractAppender(
                "xml-route-config-warnings-" + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                String message = event.getMessage().getFormattedMessage();
                if (event.getLevel() == Level.WARN && message.contains("xml-unmatched-route-config")) {
                    warnings.add(message);
                }
            }
        };
        appender.start();
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        logging.getConfiguration().getRootLogger().addAppender(appender, Level.WARN, null);
        try (ClassPathXmlApplicationContext applicationContext = new ClassPathXmlApplicationContext(
                "org/apache/camel/spring/SpringRouteConfigurationIdWarningTest.xml")) {
            // a typo: the route still starts, but with no route configuration, also not the default one
            CamelContext camelContext = applicationContext.getBean(CamelContext.class);
            assertThat(camelContext.getRoute("xml-unmatched-route-config").getConfigurationId()).isNull();
            assertThat(warnings).singleElement().asString()
                    .contains("retryErrors")
                    .contains("does not match any route configuration");
        } finally {
            logging.getConfiguration().getRootLogger().removeAppender(appender.getName());
            appender.stop();
        }
    }

}
