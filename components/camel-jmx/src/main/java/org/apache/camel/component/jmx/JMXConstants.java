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

import org.apache.camel.spi.Metadata;

public final class JMXConstants {

    /**
     * The handback object that the consumer registered with its notification listener: the value of the handback
     * option, or the monitor MBean when monitorType is set.
     */
    @Metadata(label = "consumer", description = "The handback object that the consumer registered with its notification"
                                                + " listener: the value of the handback option, or the monitor MBean when"
                                                + " monitorType is set.",
              javaType = "Object")
    public static final String JMX_HANDBACK = "jmx.handback";

    private JMXConstants() {

    }
}
