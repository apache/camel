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
package org.apache.camel.component.discord.client;

import java.util.HashSet;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides how loudly the problems of a gateway session are logged. A connection that is lost and resumed at once is
 * routine. An outage, a lost session, a used up quota and each kind of unexpected failure are reported once until the
 * session is ready again, and so is the end of what was reported.
 */
final class GatewayLog {

    private static final Logger LOG = LoggerFactory.getLogger(DiscordGateway.class);

    private final Set<String> reportedFailures = new HashSet<>();
    private boolean wasReady;
    private boolean ready;
    private boolean outageReported;
    private boolean quotaReported;
    private boolean anythingReported;

    /**
     * @param reason      why the connection is lost or could not be made, without anything secret
     * @param sessionLost whether a session was given up, so that it cannot be resumed
     * @param unexpected  the class of an unexpected failure, or null
     */
    void disconnected(String reason, boolean sessionLost, String unexpected, long delay) {
        // when the session was not ready since the last loss, this is an attempt to connect again that has failed
        boolean outage = wasReady && !ready;
        ready = false;
        boolean newFailure = unexpected != null && reportedFailures.add(unexpected);
        if (!sessionLost && !newFailure && (!outage || outageReported)) {
            LOG.debug("{}, connecting again in {} ms", reason, delay);
            return;
        }
        outageReported |= outage;
        anythingReported = true;
        LOG.warn("{}{}, connecting again in {} ms", reason,
                sessionLost ? ". The session cannot be resumed and messages may have been missed" : "", delay);
    }

    void quotaUsedUp(String reason) {
        if (quotaReported) {
            LOG.debug(reason);
            return;
        }
        quotaReported = true;
        anythingReported = true;
        LOG.warn(reason);
    }

    void ready() {
        if (anythingReported) {
            LOG.info("The connection to the Discord gateway is back");
        }
        wasReady = true;
        ready = true;
        outageReported = false;
        quotaReported = false;
        anythingReported = false;
        reportedFailures.clear();
    }

    boolean wasReady() {
        return wasReady;
    }
}
