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
package org.apache.camel.component.reactive.streams;

import org.apache.camel.spi.Metadata;

/**
 * Useful constants used in the Camel Reactive Streams component.
 */
public final class ReactiveStreamsConstants {

    public static final String SCHEME = "reactive-streams";
    public static final String SERVICE_PATH = "META-INF/services/org/apache/camel/reactive-streams/";
    public static final String DEFAULT_SERVICE_NAME = "default-service";

    /**
     * The Reactive Streams signal that the exchange routed by the consumer comes from: onNext (the exchange carries an
     * item), onComplete (the end of the stream, only routed with forwardOnComplete) or onError (the error as body, only
     * routed with forwardOnError).
     */
    @Metadata(label = "consumer", javaType = "String",
              description = "The Reactive Streams signal that the exchange routed by the consumer comes from: onNext (the"
                            + " exchange carries an item), onComplete (the end of the stream, only routed with"
                            + " forwardOnComplete) or onError (the error as body, only routed with forwardOnError).")
    public static final String REACTIVE_STREAMS_EVENT_TYPE = "CamelReactiveStreamsEventType";
    /**
     * Internal: the DispatchCallback that the producer sets on the exchange it publishes. The engine calls it once
     * every Subscriber of the stream received the exchange (or it was discarded), which completes the exchange, and the
     * producer then removes the header.
     */
    @Metadata(description = "Internal: the DispatchCallback that the producer sets on the exchange it publishes. The"
                            + " engine calls it once every Subscriber of the stream received the exchange (or it was"
                            + " discarded), which completes the exchange, and the producer then removes the header.",
              javaType = "org.apache.camel.component.reactive.streams.api.DispatchCallback")
    public static final String REACTIVE_STREAMS_CALLBACK = "CamelReactiveStreamsCallback";

    private ReactiveStreamsConstants() {
    }

}
