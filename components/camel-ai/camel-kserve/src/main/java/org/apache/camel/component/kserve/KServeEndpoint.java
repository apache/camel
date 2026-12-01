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
package org.apache.camel.component.kserve;

import java.util.concurrent.TimeUnit;

import inference.GRPCInferenceServiceGrpc;
import io.grpc.ChannelCredentials;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Send inference requests to an AI model server over the KServe Open Inference Protocol v2 gRPC API, and check the
 * readiness, liveness and metadata of the server and its models.
 */
@UriEndpoint(firstVersion = "4.10.0", scheme = "kserve", title = "KServe",
             syntax = "kserve:api", producerOnly = true,
             category = { Category.AI }, headersClass = KServeConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.POJO,
                                  byOption = {
                                          @BodyType.When(option = "api", value = "model/ready",
                                                         carriers = { Carrier.NULL, Carrier.POJO }),
                                          @BodyType.When(option = "api", value = "model/metadata",
                                                         carriers = { Carrier.NULL, Carrier.POJO }),
                                          @BodyType.When(option = "api", value = "server/ready", carriers = Carrier.ANY),
                                          @BodyType.When(option = "api", value = "server/live", carriers = Carrier.ANY),
                                          @BodyType.When(option = "api", value = "server/metadata",
                                                         carriers = Carrier.ANY) },
                                  description = "infer takes the protobuf ModelInferRequest with the input tensors, or"
                                                + " its Builder. Another body that is not empty, such as text, JSON,"
                                                + " bytes or a Map, is not parsed and fails the exchange with an"
                                                + " InvalidPayloadException that names the request of the api: build the"
                                                + " protobuf request before the endpoint. No body, a blank String or an"
                                                + " empty byte array builds the request from the options and headers"
                                                + " only, which is all model/ready and model/metadata need; they read a"
                                                + " ModelReadyRequest or ModelMetadataRequest when the body is one. The"
                                                + " server apis do not use the body. The model comes from the"
                                                + " CamelKServeModelName header, or else the modelName option"),
           producerOut = @BodyType(value = Carrier.POJO,
                                   byOption = {
                                           @BodyType.When(option = "api", value = "infer", carriers = Carrier.POJO,
                                                          javaType = "inference.GrpcPredictV2$ModelInferResponse"),
                                           @BodyType.When(option = "api", value = "model/ready", carriers = Carrier.POJO,
                                                          javaType = "inference.GrpcPredictV2$ModelReadyResponse"),
                                           @BodyType.When(option = "api", value = "model/metadata", carriers = Carrier.POJO,
                                                          javaType = "inference.GrpcPredictV2$ModelMetadataResponse"),
                                           @BodyType.When(option = "api", value = "server/ready", carriers = Carrier.POJO,
                                                          javaType = "inference.GrpcPredictV2$ServerReadyResponse"),
                                           @BodyType.When(option = "api", value = "server/live", carriers = Carrier.POJO,
                                                          javaType = "inference.GrpcPredictV2$ServerLiveResponse"),
                                           @BodyType.When(option = "api", value = "server/metadata", carriers = Carrier.POJO,
                                                          javaType = "inference.GrpcPredictV2$ServerMetadataResponse") },
                                   description = "The protobuf response of the api, such as a ModelInferResponse whose"
                                                 + " outputs are often in its raw output contents as bytes, or a"
                                                 + " ModelReadyResponse with the ready flag"))
public class KServeEndpoint extends DefaultEndpoint {

    /**
     * The KServe API spec: <a href=
     * "https://github.com/kserve/open-inference-protocol/blob/main/specification/protocol/inference_grpc.md">open-inference-protocol/specification/protocol/inference_grpc.md</a>
     */
    @UriPath(enums = "infer,model/ready,model/metadata,server/ready,server/live,server/metadata",
             description = "The Open Inference Protocol v2 gRPC API of the GRPCInferenceService to call: infer"
                           + " (ModelInfer, run inference with a model), model/ready (ModelReady, whether a model is"
                           + " ready for inference), model/metadata (ModelMetadata, the versions, platform, inputs and"
                           + " outputs of a model), server/ready (ServerReady), server/live (ServerLive) or"
                           + " server/metadata (ServerMetadata, the name, version and extensions of the server)")
    @Metadata(required = true)
    private final String api;

    @UriParam
    private KServeConfiguration configuration;

    private ManagedChannel channel;
    private GRPCInferenceServiceGrpc.GRPCInferenceServiceBlockingStub inferenceService;

    public KServeEndpoint(String uri, KServeComponent component, String path,
                          KServeConfiguration configuration) {
        super(uri, component);
        this.api = path;
        this.configuration = configuration;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        ChannelCredentials credentials = configuration.getCredentials() != null
                ? configuration.getCredentials()
                : InsecureChannelCredentials.create();
        channel = Grpc.newChannelBuilder(configuration.getTarget(), credentials).build();
        inferenceService = GRPCInferenceServiceGrpc.newBlockingStub(channel);
    }

    @Override
    public void doStop() throws Exception {
        super.doStop();

        // Close the channel if it was created (doInit may have failed before assigning it)
        if (channel != null) {
            channel.shutdown();
            channel.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Override
    public Producer createProducer() {
        return new KServeProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) {
        throw new UnsupportedOperationException("Consumer not supported");
    }

    public String getApi() {
        return api;
    }

    public KServeConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(KServeConfiguration configuration) {
        this.configuration = configuration;
    }

    public GRPCInferenceServiceGrpc.GRPCInferenceServiceBlockingStub getInferenceService() {
        return inferenceService;
    }
}
