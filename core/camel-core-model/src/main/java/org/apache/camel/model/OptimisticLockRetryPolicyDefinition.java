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
package org.apache.camel.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlRootElement;

import org.apache.camel.spi.Metadata;

/**
 * To configure optimistic locking
 */
@Metadata(label = "configuration",
          description = "Configures the retry policy for optimistic locking in the Aggregate EIP, controlling retry attempts and delays on version conflicts")
@XmlRootElement(name = "optimisticLockRetryPolicy")
@XmlAccessorType(XmlAccessType.FIELD)
public class OptimisticLockRetryPolicyDefinition {

    @XmlAttribute
    @Metadata(javaType = "java.lang.Integer",
              description = "Sets the maximum number of retries before giving up on acquiring the optimistic lock.")
    private String maximumRetries;
    @XmlAttribute
    @Metadata(javaType = "java.time.Duration", defaultValue = "50",
              description = "Sets the delay in milliseconds between retry attempts when the optimistic lock fails.")
    private String retryDelay;
    @XmlAttribute
    @Metadata(javaType = "java.time.Duration", defaultValue = "1000",
              description = "Sets the upper bound on retry delay in milliseconds to prevent delays from growing unbounded when using exponential or random backoff.")
    private String maximumRetryDelay;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "true",
              description = "Whether to enable exponential backoff, so each subsequent retry delay is doubled until the maximum retry delay is reached.")
    private String exponentialBackOff;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "Whether to enable random backoff, which uses a random delay between 0 and the computed retry delay to avoid thundering herd problems.")
    private String randomBackOff;

    public OptimisticLockRetryPolicyDefinition() {
    }

    protected OptimisticLockRetryPolicyDefinition(OptimisticLockRetryPolicyDefinition source) {
        this.maximumRetries = source.maximumRetries;
        this.retryDelay = source.retryDelay;
        this.maximumRetryDelay = source.maximumRetryDelay;
        this.exponentialBackOff = source.exponentialBackOff;
        this.randomBackOff = source.randomBackOff;
    }

    public OptimisticLockRetryPolicyDefinition copyDefinition() {
        return new OptimisticLockRetryPolicyDefinition(this);
    }

    /**
     * Sets the maximum number of retries before giving up on acquiring the optimistic lock.
     */
    public OptimisticLockRetryPolicyDefinition maximumRetries(int maximumRetries) {
        return maximumRetries(String.valueOf(maximumRetries));
    }

    public OptimisticLockRetryPolicyDefinition maximumRetries(String maximumRetries) {
        setMaximumRetries(maximumRetries);
        return this;
    }

    public String getMaximumRetries() {
        return maximumRetries;
    }

    public void setMaximumRetries(String maximumRetries) {
        this.maximumRetries = maximumRetries;
    }

    /**
     * Sets the delay in milliseconds between retry attempts when the optimistic lock fails.
     */
    public OptimisticLockRetryPolicyDefinition retryDelay(long retryDelay) {
        return retryDelay(Long.toString(retryDelay));
    }

    /**
     * Sets the delay in milliseconds between retry attempts when the optimistic lock fails.
     */
    public OptimisticLockRetryPolicyDefinition retryDelay(String retryDelay) {
        setRetryDelay(retryDelay);
        return this;
    }

    public String getRetryDelay() {
        return retryDelay;
    }

    public void setRetryDelay(String retryDelay) {
        this.retryDelay = retryDelay;
    }

    /**
     * Sets the upper bound on retry delay in milliseconds to prevent delays from growing unbounded when using
     * exponential or random backoff.
     */
    public OptimisticLockRetryPolicyDefinition maximumRetryDelay(long maximumRetryDelay) {
        return maximumRetryDelay(Long.toString(maximumRetryDelay));
    }

    /**
     * Sets the upper bound on retry delay in milliseconds to prevent delays from growing unbounded when using
     * exponential or random backoff.
     */
    public OptimisticLockRetryPolicyDefinition maximumRetryDelay(String maximumRetryDelay) {
        setMaximumRetryDelay(maximumRetryDelay);
        return this;
    }

    public String getMaximumRetryDelay() {
        return maximumRetryDelay;
    }

    public void setMaximumRetryDelay(String maximumRetryDelay) {
        this.maximumRetryDelay = maximumRetryDelay;
    }

    /**
     * Whether to enable exponential backoff, so each subsequent retry delay is doubled until the maximum retry delay is
     * reached.
     */
    public OptimisticLockRetryPolicyDefinition exponentialBackOff() {
        return exponentialBackOff(true);
    }

    public OptimisticLockRetryPolicyDefinition exponentialBackOff(boolean exponentialBackOff) {
        return exponentialBackOff(Boolean.toString(exponentialBackOff));
    }

    public OptimisticLockRetryPolicyDefinition exponentialBackOff(String exponentialBackOff) {
        setExponentialBackOff(exponentialBackOff);
        return this;
    }

    public String getExponentialBackOff() {
        return exponentialBackOff;
    }

    public void setExponentialBackOff(String exponentialBackOff) {
        this.exponentialBackOff = exponentialBackOff;
    }

    public OptimisticLockRetryPolicyDefinition randomBackOff() {
        return randomBackOff(true);
    }

    /**
     * Whether to enable random backoff, which uses a random delay between 0 and the computed retry delay to avoid
     * thundering herd problems.
     */
    public OptimisticLockRetryPolicyDefinition randomBackOff(boolean randomBackOff) {
        return randomBackOff(String.valueOf(randomBackOff));
    }

    public OptimisticLockRetryPolicyDefinition randomBackOff(String randomBackOff) {
        setRandomBackOff(randomBackOff);
        return this;
    }

    public String getRandomBackOff() {
        return randomBackOff;
    }

    public void setRandomBackOff(String randomBackOff) {
        this.randomBackOff = randomBackOff;
    }
}
