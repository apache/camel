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
package org.apache.camel.component.ignite.idgen;

import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.ignite.AbstractIgniteEndpoint;
import org.apache.camel.component.ignite.IgniteConstants;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.util.ObjectHelper;
import org.apache.ignite.IgniteAtomicSequence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.ignite.IgniteConstants.SCHEME_IDGEN;

/**
 * Generate unique IDs from an Ignite atomic sequence that the nodes of the cluster share.
 *
 * This endpoint only supports producers.
 */
@UriEndpoint(firstVersion = "2.17.0", scheme = SCHEME_IDGEN, title = "Ignite ID Generator", syntax = "ignite-idgen:name",
             category = { Category.CACHE, Category.CLUSTERING }, producerOnly = true, headersClass = IgniteConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = {
                                          @BodyType.When(option = "operation", value = "ADD_AND_GET",
                                                         carriers = { Carrier.VALUE, Carrier.TEXT }),
                                          @BodyType.When(option = "operation", value = "GET_AND_ADD",
                                                         carriers = { Carrier.VALUE, Carrier.TEXT }) },
                                  description = "ADD_AND_GET and GET_AND_ADD add the body to the sequence: a number, or text"
                                                + " of one; no body fails. The other operations do not use the body. The"
                                                + " operation is the operation option or the CamelIgniteIdGenOperation header;"
                                                + " with neither the producer fails"),
           producerOut = @BodyType(value = Carrier.VALUE, javaType = "java.lang.Long",
                                   description = "The value of the sequence, as a Long"))
public class IgniteIdGenEndpoint extends AbstractIgniteEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(IgniteIdGenEndpoint.class);

    @UriPath
    @Metadata(required = true,
              description = "The name of the IgniteAtomicSequence. It is created with initialValue when it does not"
                            + " exist.")
    private String name;

    @UriParam(label = "producer",
              description = "The number of sequence values that this node reserves at once"
                            + " (IgniteAtomicSequence.batchSize). By default the atomicSequenceReserveSize of the"
                            + " AtomicConfiguration of Ignite, 1000. Must be above 0.")
    private Integer batchSize;

    @UriParam(label = "producer", defaultValue = "0",
              description = "The value of the sequence when this endpoint creates it. Ignored when the sequence"
                            + " exists.")
    private Long initialValue = 0L;

    @UriParam(label = "producer",
              description = "The operation on the sequence, which returns its value as a Long: GET,"
                            + " INCREMENT_AND_GET, GET_AND_INCREMENT, and ADD_AND_GET and GET_AND_ADD, which add the"
                            + " number in the body. The CamelIgniteIdGenOperation header overrides it; with neither,"
                            + " the producer fails.")
    private IgniteIdGenOperation operation;

    public IgniteIdGenEndpoint(String endpointUri, String remaining, Map<String, Object> parameters,
                               IgniteIdGenComponent igniteComponent) {
        super(endpointUri, igniteComponent);
        name = remaining;

        ObjectHelper.notNull(name, "ID Generator name");
    }

    @Override
    public Producer createProducer() throws Exception {
        IgniteAtomicSequence atomicSeq = ignite().atomicSequence(name, initialValue, false);

        if (atomicSeq == null) {
            atomicSeq = ignite().atomicSequence(name, initialValue, true);
            LOG.info("Created AtomicSequence of ID Generator with name {}.", name);
        }

        if (batchSize != null) {
            atomicSeq.batchSize(batchSize);
        }

        return new IgniteIdGenProducer(this, atomicSeq);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("The Ignite Id Generator endpoint doesn't support consumers.");
    }

    public String getName() {
        return name;
    }

    /**
     * The name of the IgniteAtomicSequence. It is created with initialValue when it does not exist.
     */
    public void setName(String name) {
        this.name = name;
    }

    public Long getInitialValue() {
        return initialValue;
    }

    /**
     * The value of the sequence when this endpoint creates it. Ignored when the sequence exists.
     */
    public void setInitialValue(Long initialValue) {
        this.initialValue = initialValue;
    }

    public IgniteIdGenOperation getOperation() {
        return operation;
    }

    /**
     * The operation on the sequence, which returns its value as a Long: GET, INCREMENT_AND_GET, GET_AND_INCREMENT, and
     * ADD_AND_GET and GET_AND_ADD, which add the number in the body. The CamelIgniteIdGenOperation header overrides it;
     * with neither, the producer fails.
     */
    public void setOperation(IgniteIdGenOperation operation) {
        this.operation = operation;
    }

    public Integer getBatchSize() {
        return batchSize;
    }

    /**
     * The number of sequence values that this node reserves at once (IgniteAtomicSequence.batchSize). By default the
     * atomicSequenceReserveSize of the AtomicConfiguration of Ignite, 1000. Must be above 0.
     */
    public void setBatchSize(Integer batchSize) {
        this.batchSize = batchSize;
    }

}
