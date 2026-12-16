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
package org.apache.camel.component.netty;

import java.io.Serializable;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Collection;
import java.util.Deque;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.stream.Collectors;

import io.netty.util.ResourceLeakDetector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.Layout;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.plugins.Plugin;
import org.apache.logging.log4j.core.config.plugins.PluginAttribute;
import org.apache.logging.log4j.core.config.plugins.PluginElement;
import org.apache.logging.log4j.core.config.plugins.PluginFactory;
import org.apache.logging.log4j.core.impl.MutableLogEvent;

@Plugin(name = "LogCaptureAppender", category = "Core", elementType = "appender", printObject = true)
public class LogCaptureAppender extends AbstractAppender {
    // the leak reports come from the thread that allocates a buffer, so from several threads
    private static final Deque<LogEvent> LOG_EVENTS = new ConcurrentLinkedDeque<>();
    private static LogCaptureAppender leakCapture;

    public LogCaptureAppender(String name, Filter filter, Layout<? extends Serializable> layout) {
        super(name, filter, layout);
    }

    public LogCaptureAppender(String name, Filter filter, Layout<? extends Serializable> layout, boolean ignoreExceptions) {
        super(name, filter, layout, ignoreExceptions);
    }

    @PluginFactory
    public static LogCaptureAppender createAppender(
            @PluginAttribute("name") final String name,
            @PluginElement("Filter") final Filter filter) {
        return new LogCaptureAppender(name, filter, null);
    }

    @Override
    public void append(LogEvent logEvent) {
        if (logEvent instanceof MutableLogEvent) {
            LOG_EVENTS.add(((MutableLogEvent) logEvent).createMemento());
        } else {
            LOG_EVENTS.add(logEvent);
        }
    }

    /**
     * Captures the leak reports of Netty for the rest of the JVM, so that the test classes can fail on them. The
     * appender is attached once and never removed, as the test classes of a fork can run concurrently.
     */
    public static synchronized void captureLeakReports() {
        if (leakCapture == null) {
            leakCapture = new LogCaptureAppender("leakCapture", null, null);
            leakCapture.start();
            ((Logger) LogManager.getLogger(ResourceLeakDetector.class)).addAppender(leakCapture);
        }
    }

    /**
     * Runs a full GC and waits until the JVM queued the references that it cleared, so that the next tracked allocation
     * reports the buffers that leaked. The JVM queues them in another thread after the GC.
     */
    public static void collectLeakedBuffers() throws InterruptedException {
        ReferenceQueue<Object> queue = new ReferenceQueue<>();
        WeakReference<Object> sentinel = new WeakReference<>(new Object(), queue);
        System.gc();
        queue.remove(10000);
        Reference.reachabilityFence(sentinel);
    }

    public static void reset() {
        LOG_EVENTS.clear();
    }

    public static Collection<LogEvent> getEvents() {
        return LOG_EVENTS;
    }

    public static Collection<LogEvent> getEvents(Class<?> cls) {
        return LOG_EVENTS.stream().filter(e -> e.getLoggerName().equals(cls.getName())).collect(Collectors.toList());
    }

    public static boolean hasEventsFor(Class<?> cls) {
        return LOG_EVENTS.stream().anyMatch(e -> e.getLoggerName().equals(cls.getName()));
    }
}
