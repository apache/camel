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
package org.apache.camel.component.snmp;

import org.apache.camel.spi.Metadata;

/**
 * The message headers of the snmp component. Named so to not clash with {@code org.snmp4j.mp.SnmpConstants}.
 */
public final class SnmpHeaderConstants {

    /**
     * The security name of a received trap: the community for an SNMPv1 or SNMPv2c trap, the user for an SNMPv3 trap.
     * Set by the trap consumer.
     */
    @Metadata(label = "consumer",
              description = "The security name of a received trap: the community for an SNMPv1 or SNMPv2c trap, the user"
                            + " for an SNMPv3 trap. Set by the trap consumer.",
              javaType = "org.snmp4j.smi.OctetString")
    public static final String SECURITY_NAME = "securityName";

    /**
     * The transport address, such as the IP address and port, of the sender of a received trap. Set by the trap
     * consumer.
     */
    @Metadata(label = "consumer",
              description = "The transport address, such as the IP address and port, of the sender of a received trap. Set"
                            + " by the trap consumer.",
              javaType = "org.snmp4j.smi.Address")
    public static final String PEER_ADDRESS = "peerAddress";

    private SnmpHeaderConstants() {
    }
}
