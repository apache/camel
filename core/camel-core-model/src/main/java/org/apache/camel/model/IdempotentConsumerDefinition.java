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
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.Expression;
import org.apache.camel.model.language.ExpressionDefinition;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.IdempotentRepository;
import org.apache.camel.spi.Metadata;

/**
 * Filters out duplicate messages
 */
@Metadata(label = "eip,flowcontrol,routing",
          aliases = { "dedup", "deduplicate" },
          description = "Filters out duplicate messages based on a unique message identifier"
                        + " and an idempotent repository that tracks previously seen IDs")
@XmlRootElement(name = "idempotentConsumer")
@XmlAccessorType(XmlAccessType.FIELD)
@BodyTypes(eipOut = @BodyType(from = "steps",
                              description = "What its steps end with; the body as it was for a duplicate message"),
           eipSteps = @BodyType(Carrier.UNCHANGED))
public class IdempotentConsumerDefinition extends OutputExpressionNode {

    @XmlTransient
    private IdempotentRepository idempotentRepositoryBean;

    @XmlAttribute
    @Metadata(javaType = "org.apache.camel.spi.IdempotentRepository",
              description = "Sets the reference name of the message id repository to use for storing processed message ids to detect duplicates."
                            + " When not set, a single KeyValueRepository in the registry is used.")
    private String idempotentRepository;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "true",
              description = "Sets whether to eagerly add the key to the idempotent repository or wait until the exchange is complete. Eager is default enabled.")
    private String eager;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "false",
              description = "Sets whether to complete the idempotent consumer eager or when the exchange is done."
                            + " If eager, then what happens to the exchange after the idempotent consumer block does not affect the state; otherwise a later failure rolls back the state.")
    private String completionEager;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "true",
              description = "Sets whether to skip duplicates or not. The default behavior is to skip duplicates."
                            + " A duplicate message has the exchange property CamelDuplicateMessage set to true.")
    private String skipDuplicate;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "true",
              description = "Sets whether to remove or keep the key on failure. The default behavior is to remove the key on failure.")
    private String removeOnFailure;

    public IdempotentConsumerDefinition() {
    }

    protected IdempotentConsumerDefinition(IdempotentConsumerDefinition source) {
        super(source);
        this.idempotentRepositoryBean = source.idempotentRepositoryBean;
        this.idempotentRepository = source.idempotentRepository;
        this.eager = source.eager;
        this.completionEager = source.completionEager;
        this.skipDuplicate = source.skipDuplicate;
        this.removeOnFailure = source.removeOnFailure;
    }

    public IdempotentConsumerDefinition(Expression messageIdExpression, IdempotentRepository idempotentRepository) {
        super(messageIdExpression);
        this.idempotentRepositoryBean = idempotentRepository;
    }

    @Override
    public IdempotentConsumerDefinition copyDefinition() {
        return new IdempotentConsumerDefinition(this);
    }

    @Override
    public String toString() {
        return "IdempotentConsumer[" + getExpression() + " -> " + getOutputs() + "]";
    }

    @Override
    public String getShortName() {
        return "idempotentConsumer";
    }

    @Override
    public String getLabel() {
        return "idempotentConsumer[" + getExpression() + "]";
    }

    // Fluent API
    // -------------------------------------------------------------------------

    /**
     * Sets the reference name of the message id repository to use for storing processed message ids to detect
     * duplicates. When not set, a single KeyValueRepository in the registry is used.
     *
     * @param  ref the reference name of message id repository
     * @return     builder
     */
    public IdempotentConsumerDefinition idempotentRepository(String ref) {
        setIdempotentRepository(ref);
        return this;
    }

    /**
     * Sets the message id repository for the idempotent consumer
     *
     * @param  idempotentRepository the repository instance of idempotent
     * @return                      builder
     */
    public IdempotentConsumerDefinition idempotentRepository(IdempotentRepository idempotentRepository) {
        this.idempotentRepositoryBean = idempotentRepository;
        return this;
    }

    /**
     * Sets whether to eagerly add the key to the idempotent repository or wait until the exchange is complete. Eager is
     * default enabled.
     *
     * @param  eager <code>true</code> to add the key before processing, <code>false</code> to wait until the exchange
     *               is complete.
     * @return       builder
     */
    public IdempotentConsumerDefinition eager(boolean eager) {
        setEager(Boolean.toString(eager));
        return this;
    }

    /**
     * Sets whether to complete the idempotent consumer eager or when the exchange is done. If eager, then what happens
     * to the exchange after the idempotent consumer block does not affect the state; otherwise a later failure rolls
     * back the state.
     *
     * @param  completionEager whether to complete eager or complete when the exchange is done
     * @return                 builder
     */
    public IdempotentConsumerDefinition completionEager(boolean completionEager) {
        setCompletionEager(Boolean.toString(completionEager));
        return this;
    }

    /**
     * Sets whether to remove or keep the key on failure. The default behavior is to remove the key on failure.
     *
     * @param  removeOnFailure <code>true</code> to remove the key, <code>false</code> to keep the key if the exchange
     *                         fails.
     * @return                 builder
     */
    public IdempotentConsumerDefinition removeOnFailure(boolean removeOnFailure) {
        setRemoveOnFailure(Boolean.toString(removeOnFailure));
        return this;
    }

    /**
     * Sets whether to skip duplicates or not. The default behavior is to skip duplicates. A duplicate message has the
     * exchange property CamelDuplicateMessage set to true.
     *
     * @param  skipDuplicate <code>true</code> to skip duplicates, <code>false</code> to allow duplicates.
     * @return               builder
     */
    public IdempotentConsumerDefinition skipDuplicate(boolean skipDuplicate) {
        setSkipDuplicate(Boolean.toString(skipDuplicate));
        return this;
    }

    @Override
    @Metadata(required = true,
              description = "The expression to compute the unique message ID used for duplicate detection. Messages with the same ID are treated as duplicates and skipped.")
    public void setExpression(ExpressionDefinition expression) {
        // override to include javadoc what the expression is used for
        super.setExpression(expression);
    }

    public IdempotentRepository getIdempotentRepositoryBean() {
        return idempotentRepositoryBean;
    }

    public String getIdempotentRepository() {
        return idempotentRepository;
    }

    public void setIdempotentRepository(String idempotentRepository) {
        this.idempotentRepository = idempotentRepository;
    }

    public void setIdempotentRepository(IdempotentRepository idempotentRepository) {
        this.idempotentRepositoryBean = idempotentRepository;
    }

    public String getEager() {
        return eager;
    }

    public void setEager(String eager) {
        this.eager = eager;
    }

    public String getSkipDuplicate() {
        return skipDuplicate;
    }

    public void setSkipDuplicate(String skipDuplicate) {
        this.skipDuplicate = skipDuplicate;
    }

    public String getRemoveOnFailure() {
        return removeOnFailure;
    }

    public void setRemoveOnFailure(String removeOnFailure) {
        this.removeOnFailure = removeOnFailure;
    }

    public String getCompletionEager() {
        return completionEager;
    }

    public void setCompletionEager(String completionEager) {
        this.completionEager = completionEager;
    }

}
