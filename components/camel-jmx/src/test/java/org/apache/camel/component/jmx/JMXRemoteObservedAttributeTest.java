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
package org.apache.camel.component.jmx;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.Map;

import javax.management.AttributeChangeNotification;
import javax.management.MBeanServer;
import javax.management.MBeanServerFactory;
import javax.management.remote.JMXConnectorServer;
import javax.management.remote.JMXConnectorServerFactory;
import javax.management.remote.JMXServiceURL;
import javax.management.remote.MBeanServerForwarder;

import org.apache.camel.component.jmx.beans.ISimpleMXBean;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests observedAttribute and stringToCompare against a "remote" JMX server that cannot load the classes of Camel, as a
 * remote JVM that does not have camel-jmx on its class path.
 */
public class JMXRemoteObservedAttributeTest extends SimpleBeanFixture {

    @RegisterExtension
    AvailablePortFinder.Port portHolder = AvailablePortFinder.find();

    JMXServiceURL url;
    JMXConnectorServer connector;
    Registry registry;

    @Override
    @AfterEach
    public void tearDown() throws Exception {
        super.tearDown();
        connector.stop();
        UnicastRemoteObject.unexportObject(registry, true);
    }

    @Override
    protected void initServer() throws Exception {
        registry = LocateRegistry.createRegistry(portHolder.getPort());

        url = new JMXServiceURL("service:jmx:rmi:///jndi/rmi://localhost:" + portHolder.getPort() + "/" + DOMAIN);
        server = MBeanServerFactory.createMBeanServer(DOMAIN);
        // the server reads the objects that the client sends (such as a notification filter) with these class loaders
        ClassLoader withoutCamel = new WithoutCamelClassLoader(getClass().getClassLoader());
        Map<String, Object> env = Map.of(JMXConnectorServerFactory.DEFAULT_CLASS_LOADER, withoutCamel);
        connector = JMXConnectorServerFactory.newJMXConnectorServer(url, env, null);
        connector.setMBeanServerForwarder(classLoaderForwarder(server, withoutCamel));
        connector.start();
    }

    /**
     * A forwarder that gives the class loader without the classes of Camel as the class loader of every MBean
     */
    private static MBeanServerForwarder classLoaderForwarder(MBeanServer target, ClassLoader classLoader) {
        return (MBeanServerForwarder) Proxy.newProxyInstance(MBeanServerForwarder.class.getClassLoader(),
                new Class<?>[] { MBeanServerForwarder.class }, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getMBeanServer":
                            return target;
                        case "setMBeanServer":
                            return null;
                        case "getClassLoaderFor":
                            return classLoader;
                        default:
                            try {
                                return method.invoke(target, args);
                            } catch (InvocationTargetException e) {
                                throw e.getCause();
                            }
                    }
                });
    }

    @Override
    protected JMXUriBuilder buildFromURI() {
        return super.buildFromURI().withServerName(url.toString())
                .withObservedAttribute("stringValue")
                .withStringToCompare("initial")
                .withFormat("raw");
    }

    @Test
    public void observedAttribute() throws Exception {
        ISimpleMXBean simpleBean = getSimpleMXBean();
        simpleBean.setStringValue("bogus");
        simpleBean.setStringValue("initial");

        getMockFixture().waitForMessages();

        AttributeChangeNotification acn = getMockFixture().getBody(0, AttributeChangeNotification.class);
        assertEquals("initial", acn.getNewValue());
    }

    private static final class WithoutCamelClassLoader extends ClassLoader {

        WithoutCamelClassLoader(ClassLoader parent) {
            super(parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("org.apache.camel.")) {
                throw new ClassNotFoundException(name);
            }
            return super.loadClass(name, resolve);
        }
    }
}
