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
package org.apache.camel.component.tensorflow.serving;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import io.grpc.Grpc;
import io.grpc.InsecureServerCredentials;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.tensorflow.example.Example;
import org.tensorflow.example.Feature;
import org.tensorflow.example.Features;
import org.tensorflow.example.FloatList;
import org.tensorflow.framework.DataType;
import org.tensorflow.framework.TensorProto;
import tensorflow.serving.Classification;
import tensorflow.serving.GetModelMetadata;
import tensorflow.serving.GetModelStatus;
import tensorflow.serving.InputOuterClass;
import tensorflow.serving.Model;
import tensorflow.serving.ModelServiceGrpc;
import tensorflow.serving.Predict;
import tensorflow.serving.PredictionServiceGrpc;
import tensorflow.serving.RegressionOuterClass;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The body the producer sends, against a local gRPC server that records the requests it receives.
 */
class TensorFlowServingProducerBodyTest extends CamelTestSupport {

    private static final String MODEL = "half_plus_two";
    private static final String JSON = "{\"inputs\": {\"x\": [1.0, 2.0, 5.0]}}";

    private static final BlockingQueue<Object> REQUESTS = new LinkedBlockingQueue<>();
    private static Server server;

    @BeforeAll
    static void startServer() throws IOException {
        server = Grpc.newServerBuilderForPort(0, InsecureServerCredentials.create())
                .addService(new RecordingModelService())
                .addService(new RecordingPredictionService())
                .build()
                .start();
    }

    @AfterAll
    static void stopServer() throws InterruptedException {
        server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    @BeforeEach
    void clearRequests() {
        REQUESTS.clear();
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getComponent("tensorflow-serving", TensorFlowServingComponent.class).getConfiguration()
                .setTarget("localhost:" + server.getPort());
        return context;
    }

    static Stream<Arguments> bodiesThatAreNotTheRequest() {
        byte[] bytes = JSON.getBytes(StandardCharsets.UTF_8);
        Map<String, Object> map = Map.of("inputs", Map.of("x", List.of(1.0, 2.0, 5.0)));
        return Stream.of(
                Arguments.of("predict", Predict.PredictRequest.class, JSON),
                Arguments.of("predict", Predict.PredictRequest.class, bytes),
                Arguments.of("predict", Predict.PredictRequest.class, map),
                Arguments.of("classify", Classification.ClassificationRequest.class, JSON),
                // the request of another api
                Arguments.of("classify", Classification.ClassificationRequest.class, predictRequest()),
                Arguments.of("regress", RegressionOuterClass.RegressionRequest.class, map),
                Arguments.of("model-status", GetModelStatus.GetModelStatusRequest.class, MODEL),
                Arguments.of("model-metadata", GetModelMetadata.GetModelMetadataRequest.class, bytes));
    }

    @ParameterizedTest
    @MethodSource("bodiesThatAreNotTheRequest")
    void bodyThatIsNotTheRequestFails(String api, Class<?> requestType, Object body) {
        Exchange exchange = send(api, body);

        InvalidPayloadException e = assertInstanceOf(InvalidPayloadException.class, exchange.getException());
        assertEquals(requestType, e.getType());
        assertTrue(e.getMessage().contains(requestType.getCanonicalName()), e.getMessage());
        assertTrue(e.getMessage().contains("the " + api + " api reads"), e.getMessage());
        assertTrue(REQUESTS.isEmpty(), "No request must be sent");
    }

    @Test
    void predictSendsTheRequestOfTheBody() {
        Predict.PredictRequest request = predictRequest();

        Exchange exchange = send("predict", request);

        assertNull(exchange.getException());
        Predict.PredictRequest sent = sent(Predict.PredictRequest.class);
        assertEquals(MODEL, sent.getModelSpec().getName());
        assertEquals(request.getInputsMap(), sent.getInputsMap());
        assertInstanceOf(Predict.PredictResponse.class, exchange.getMessage().getBody());
    }

    @Test
    void predictSendsTheRequestOfABuilderBody() {
        Predict.PredictRequest.Builder builder = predictRequest().toBuilder();

        Exchange exchange = send("predict", builder);

        assertNull(exchange.getException());
        assertEquals(builder.getInputsMap(), sent(Predict.PredictRequest.class).getInputsMap());
    }

    @Test
    void predictWithoutBodySendsTheModelOnly() {
        Exchange exchange = send("predict", null);

        assertNull(exchange.getException());
        Predict.PredictRequest sent = sent(Predict.PredictRequest.class);
        assertEquals(MODEL, sent.getModelSpec().getName());
        assertEquals(0, sent.getInputsCount());
    }

    @Test
    void classifySendsTheInputOfTheBody() {
        InputOuterClass.Input input = input();

        Exchange exchange = send("classify", input);

        assertNull(exchange.getException());
        Classification.ClassificationRequest sent = sent(Classification.ClassificationRequest.class);
        assertEquals(MODEL, sent.getModelSpec().getName());
        assertEquals(input, sent.getInput());
    }

    @Test
    void regressSendsTheInputOfTheBody() {
        InputOuterClass.Input input = input();

        Exchange exchange = send("regress", input);

        assertNull(exchange.getException());
        assertEquals(input, sent(RegressionOuterClass.RegressionRequest.class).getInput());
    }

    @Test
    void modelStatusWithoutBodyAsksForTheModelOfTheOptions() {
        Exchange exchange = send("model-status", null);

        assertNull(exchange.getException());
        assertEquals(MODEL, sent(GetModelStatus.GetModelStatusRequest.class).getModelSpec().getName());
        assertInstanceOf(GetModelStatus.GetModelStatusResponse.class, exchange.getMessage().getBody());
    }

    static Stream<Object> emptyBodies() {
        return Stream.of("", " \n", new byte[0]);
    }

    @ParameterizedTest
    @MethodSource("emptyBodies")
    void modelStatusWithAnEmptyBodyAsksForTheModelOfTheOptions(Object body) {
        Exchange exchange = send("model-status", body);

        assertNull(exchange.getException());
        assertEquals(MODEL, sent(GetModelStatus.GetModelStatusRequest.class).getModelSpec().getName());
    }

    @Test
    void modelMetadataWithoutBodyAsksForSignatureDef() {
        Exchange exchange = send("model-metadata", null);

        assertNull(exchange.getException());
        GetModelMetadata.GetModelMetadataRequest sent = sent(GetModelMetadata.GetModelMetadataRequest.class);
        assertEquals(MODEL, sent.getModelSpec().getName());
        assertEquals(List.of("signature_def"), sent.getMetadataFieldList());
    }

    @Test
    void modelMetadataAsksOnceForSignatureDefWhenTheRequestNamesIt() {
        GetModelMetadata.GetModelMetadataRequest request = GetModelMetadata.GetModelMetadataRequest.newBuilder()
                .addMetadataField("signature_def")
                .build();

        Exchange exchange = send("model-metadata", request);

        assertNull(exchange.getException());
        GetModelMetadata.GetModelMetadataRequest sent = sent(GetModelMetadata.GetModelMetadataRequest.class);
        assertEquals(MODEL, sent.getModelSpec().getName());
        assertEquals(List.of("signature_def"), sent.getMetadataFieldList());
    }

    @Test
    void modelMetadataAsksForSignatureDefWhenTheRequestNamesNoField() {
        GetModelMetadata.GetModelMetadataRequest request = GetModelMetadata.GetModelMetadataRequest.newBuilder()
                .setModelSpec(Model.ModelSpec.newBuilder().setName("other"))
                .build();

        Exchange exchange = send("model-metadata", request);

        assertNull(exchange.getException());
        GetModelMetadata.GetModelMetadataRequest sent = sent(GetModelMetadata.GetModelMetadataRequest.class);
        assertEquals("other", sent.getModelSpec().getName());
        assertEquals(List.of("signature_def"), sent.getMetadataFieldList());
    }

    @Test
    void predictWithoutModelNameOptionUsesTheModelSpecOfTheBody() {
        Predict.PredictRequest request = predictRequest().toBuilder()
                .setModelSpec(Model.ModelSpec.newBuilder().setName("other"))
                .build();

        Exchange exchange = template.send("tensorflow-serving:predict", e -> e.getMessage().setBody(request));

        assertNull(exchange.getException());
        assertEquals("other", sent(Predict.PredictRequest.class).getModelSpec().getName());
    }

    @ParameterizedTest
    @ValueSource(strings = { "model-status", "model-metadata", "classify", "regress", "predict" })
    void noModelNameFails(String api) {
        Exchange exchange = template.send("tensorflow-serving:" + api, e -> {
        });

        IllegalArgumentException e = assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(e.getMessage().contains("modelName option"), e.getMessage());
        assertTrue(e.getMessage().contains(TensorFlowServingConstants.MODEL_NAME), e.getMessage());
        assertTrue(REQUESTS.isEmpty(), "No request must be sent");
    }

    @Test
    void versionHeaderReplacesTheVersionLabelOption() {
        Exchange exchange = template.send("tensorflow-serving:predict?modelName=" + MODEL + "&modelVersionLabel=stable",
                e -> e.getMessage().setHeader(TensorFlowServingConstants.MODEL_VERSION, 7L));

        assertNull(exchange.getException());
        Model.ModelSpec spec = sent(Predict.PredictRequest.class).getModelSpec();
        assertEquals(Model.ModelSpec.VersionChoiceCase.VERSION, spec.getVersionChoiceCase());
        assertEquals(7L, spec.getVersion().getValue());
    }

    @Test
    void versionLabelHeaderReplacesTheVersionOption() {
        Exchange exchange = template.send("tensorflow-serving:predict?modelName=" + MODEL + "&modelVersion=3",
                e -> e.getMessage().setHeader(TensorFlowServingConstants.MODEL_VERSION_LABEL, "canary"));

        assertNull(exchange.getException());
        Model.ModelSpec spec = sent(Predict.PredictRequest.class).getModelSpec();
        assertEquals(Model.ModelSpec.VersionChoiceCase.VERSION_LABEL, spec.getVersionChoiceCase());
        assertEquals("canary", spec.getVersionLabel());
    }

    @Test
    void versionOptionWithoutHeaders() {
        Exchange exchange = template.send("tensorflow-serving:predict?modelName=" + MODEL + "&modelVersion=3", e -> {
        });

        assertNull(exchange.getException());
        assertEquals(3L, sent(Predict.PredictRequest.class).getModelSpec().getVersion().getValue());
    }

    @Test
    void versionAndVersionLabelOptionsWarnOnceAndUseTheLabel() {
        // a unique label, so warnings of other endpoints in the same JVM are not counted
        String label = "stable-" + UUID.randomUUID();
        String uri = "tensorflow-serving:predict?modelName=" + MODEL + "&modelVersion=3&modelVersionLabel=" + label;
        Logger logger = (Logger) LogManager.getLogger(TensorFlowServingEndpoint.class);
        // the test classes may run in parallel: an appender attached while another one still starts log4j is lost
        LoggerContext logging = logger.getContext();
        await().atMost(30, TimeUnit.SECONDS).until(logging::isStarted);
        WarnCaptor captor = new WarnCaptor();
        logger.addAppender(captor);
        // addAppender creates a non-additive logger config, which would hide this logger from the root appenders
        logger.setAdditive(true);
        try {
            Exchange first = template.send(uri, e -> {
            });
            Exchange second = template.send(uri, e -> {
            });

            assertNull(first.getException());
            assertNull(second.getException());
            List<String> warnings = captor.messages.stream().filter(m -> m.contains(label)).toList();
            assertEquals(1, warnings.size(), () -> "Warnings: " + captor.messages);
            assertTrue(warnings.get(0).contains("modelVersionLabel is used and modelVersion is ignored"), warnings.get(0));
            for (int i = 0; i < 2; i++) {
                Model.ModelSpec spec = sent(Predict.PredictRequest.class).getModelSpec();
                assertEquals(Model.ModelSpec.VersionChoiceCase.VERSION_LABEL, spec.getVersionChoiceCase());
                assertEquals(label, spec.getVersionLabel());
            }
        } finally {
            logger.removeAppender(captor);
            captor.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "model-status", "predict" })
    @Timeout(20)
    void configuredDeadlineBoundsAnUnansweredCall(String api) {
        Exchange exchange = template.send(
                "tensorflow-serving:" + api + "?modelName=unresponsive&rpcDeadline=250", e -> {
                });

        StatusRuntimeException failure = assertInstanceOf(StatusRuntimeException.class, exchange.getException());
        assertEquals(Status.Code.DEADLINE_EXCEEDED, failure.getStatus().getCode());
    }

    private Exchange send(String api, Object body) {
        return template.send("tensorflow-serving:" + api + "?modelName=" + MODEL, e -> e.getMessage().setBody(body));
    }

    private static <T> T sent(Class<T> type) {
        return assertInstanceOf(type, REQUESTS.poll(), "The request the server received");
    }

    private static Predict.PredictRequest predictRequest() {
        return Predict.PredictRequest.newBuilder()
                .putInputs("x", TensorProto.newBuilder()
                        .setDtype(DataType.DT_FLOAT)
                        .addFloatVal(1.0f)
                        .addFloatVal(2.0f)
                        .addFloatVal(5.0f)
                        .build())
                .build();
    }

    private static InputOuterClass.Input input() {
        return InputOuterClass.Input.newBuilder()
                .setExampleList(InputOuterClass.ExampleList.newBuilder()
                        .addExamples(Example.newBuilder()
                                .setFeatures(Features.newBuilder()
                                        .putFeature("x", Feature.newBuilder()
                                                .setFloatList(FloatList.newBuilder().addValue(1.0f))
                                                .build()))))
                .build();
    }

    private static <T> void reply(Object request, T response, StreamObserver<T> observer) {
        REQUESTS.add(request);
        observer.onNext(response);
        observer.onCompleted();
    }

    private static final class WarnCaptor extends AbstractAppender {
        private final List<String> messages = new CopyOnWriteArrayList<>();

        WarnCaptor() {
            super("TensorFlowServingProducerBodyTestCaptor", null, null, false, Property.EMPTY_ARRAY);
            start();
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel() == Level.WARN) {
                messages.add(event.getMessage().getFormattedMessage());
            }
        }
    }

    private static final class RecordingModelService extends ModelServiceGrpc.ModelServiceImplBase {

        @Override
        public void getModelStatus(
                GetModelStatus.GetModelStatusRequest request,
                StreamObserver<GetModelStatus.GetModelStatusResponse> observer) {
            if ("unresponsive".equals(request.getModelSpec().getName())) {
                // Leave this RPC open until the client cancels it.
                return;
            }
            reply(request, GetModelStatus.GetModelStatusResponse.getDefaultInstance(), observer);
        }
    }

    private static final class RecordingPredictionService extends PredictionServiceGrpc.PredictionServiceImplBase {

        @Override
        public void classify(
                Classification.ClassificationRequest request,
                StreamObserver<Classification.ClassificationResponse> observer) {
            Classification.ClassificationResponse response = Classification.ClassificationResponse.newBuilder()
                    .setModelSpec(request.getModelSpec())
                    .build();
            reply(request, response, observer);
        }

        @Override
        public void regress(
                RegressionOuterClass.RegressionRequest request,
                StreamObserver<RegressionOuterClass.RegressionResponse> observer) {
            RegressionOuterClass.RegressionResponse response = RegressionOuterClass.RegressionResponse.newBuilder()
                    .setModelSpec(request.getModelSpec())
                    .build();
            reply(request, response, observer);
        }

        @Override
        public void predict(Predict.PredictRequest request, StreamObserver<Predict.PredictResponse> observer) {
            if ("unresponsive".equals(request.getModelSpec().getName())) {
                // Leave this RPC open until the client cancels it.
                return;
            }
            reply(request, Predict.PredictResponse.newBuilder().setModelSpec(request.getModelSpec()).build(), observer);
        }

        @Override
        public void getModelMetadata(
                GetModelMetadata.GetModelMetadataRequest request,
                StreamObserver<GetModelMetadata.GetModelMetadataResponse> observer) {
            reply(request,
                    GetModelMetadata.GetModelMetadataResponse.newBuilder().setModelSpec(request.getModelSpec()).build(),
                    observer);
        }
    }
}
