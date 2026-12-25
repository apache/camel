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
package org.apache.camel.component.aws.common;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.apache.camel.Exchange;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.core.SdkField;
import software.amazon.awssdk.core.SdkPojo;
import software.amazon.awssdk.core.protocol.MarshallLocation;
import software.amazon.awssdk.core.protocol.MarshallingType;
import software.amazon.awssdk.core.traits.LocationTrait;
import software.amazon.awssdk.core.util.DefaultSdkAutoConstructList;
import software.amazon.awssdk.core.util.DefaultSdkAutoConstructMap;
import software.amazon.awssdk.services.sts.model.Credentials;
import software.amazon.awssdk.services.sts.model.GetCallerIdentityResponse;

import static org.assertj.core.api.Assertions.assertThat;

class AwsJsonUtilTest {

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private Exchange transform(Object body) {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(body);
        AwsJsonUtil.transform(exchange.getMessage());
        return exchange;
    }

    @Test
    void serializesAwsModelObjectAsJson() throws Exception {
        GetCallerIdentityResponse response = GetCallerIdentityResponse.builder()
                .account("123456789012")
                .arn("arn:aws:iam::123456789012:user/rohan")
                .userId("AIDA123")
                .build();

        Exchange exchange = transform(response);

        assertThat(exchange.getMessage().getBody()).isInstanceOf(String.class);
        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertThat(json.getString("Account")).isEqualTo("123456789012");
        assertThat(json.getString("Arn")).isEqualTo("arn:aws:iam::123456789012:user/rohan");
        assertThat(json.getString("UserId")).isEqualTo("AIDA123");
        assertThat(json.containsKey("sdkHttpResponse")).isFalse();
        assertThat(json.containsKey("responseMetadata")).isFalse();
        assertThat(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE)).isEqualTo("application/json");
    }

    @Test
    void serializesListOfAwsModelObjectsAsJsonArray() throws Exception {
        List<GetCallerIdentityResponse> responses = List.of(
                GetCallerIdentityResponse.builder().account("111").build(),
                GetCallerIdentityResponse.builder().account("222").build());

        Exchange exchange = transform(responses);

        assertThat(exchange.getMessage().getBody()).isInstanceOf(String.class);
        JsonArray json = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertThat(json).hasSize(2);
        assertThat(json.getJsonObject(0).getString("Account")).isEqualTo("111");
        assertThat(json.getJsonObject(1).getString("Account")).isEqualTo("222");
        assertThat(json.getJsonObject(0).containsKey("sdkHttpResponse")).isFalse();
        assertThat(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE)).isEqualTo("application/json");
    }

    @Test
    void serializesEmptyListAsJsonArray() {
        Exchange exchange = transform(List.of());

        assertThat(exchange.getMessage().getBody()).isEqualTo("[]");
        assertThat(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE)).isEqualTo("application/json");
    }

    @Test
    void serializesInstantAsEpochMillis() throws Exception {
        Credentials credentials = Credentials.builder()
                .accessKeyId("AKIA")
                .secretAccessKey("secret")
                .sessionToken("token")
                .expiration(Instant.ofEpochSecond(1767323045L, 123_000_000))
                .build();

        Exchange exchange = transform(credentials);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertThat(json.getLong("Expiration")).isEqualTo(1767323045123L);
        assertThat(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE)).isEqualTo("application/json");
    }

    @Test
    void serializesSdkBytesAsBase64() throws Exception {
        Exchange exchange = transform(new BinaryModel());

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertThat(json.getString("Data")).isEqualTo("YWJj");
        assertThat(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE)).isEqualTo("application/json");
    }

    @Test
    void omitsUnsetCollectionsAndWritesSetEmptyCollections() throws Exception {
        Exchange unset = transform(new CollectionModel(
                DefaultSdkAutoConstructList.getInstance(),
                DefaultSdkAutoConstructMap.getInstance()));
        JsonObject unsetJson = (JsonObject) Jsoner.deserialize(unset.getMessage().getBody(String.class));
        assertThat(unsetJson.containsKey("Items")).isFalse();
        assertThat(unsetJson.containsKey("Labels")).isFalse();

        Exchange empty = transform(new CollectionModel(List.of(), Map.of()));
        JsonObject emptyJson = (JsonObject) Jsoner.deserialize(empty.getMessage().getBody(String.class));
        assertThat(emptyJson.getJsonArray("Items")).isEmpty();
        assertThat(emptyJson.getJsonObject("Labels")).isEmpty();
    }

    @Test
    void serializesEnumAsName() throws Exception {
        Exchange exchange = transform(new EnumModel());

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertThat(json.getString("Color")).isEqualTo("GREEN");
    }

    @Test
    void serializesNestedModelAndListOfModels() throws Exception {
        Exchange exchange = transform(new ParentModel());

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertThat(json.getJsonObject("Child").getString("Name")).isEqualTo("one");
        JsonArray children = json.getJsonArray("Children");
        assertThat(children).hasSize(2);
        assertThat(children.getJsonObject(0).getString("Name")).isEqualTo("two");
        assertThat(children.getJsonObject(1).getString("Name")).isEqualTo("three");
    }

    @Test
    void passesThroughStringBytesStreamsFilesNullAndOtherBodies(@TempDir Path dir) throws Exception {
        String text = "{\"key\":\"value\"}";
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        Path file = Files.writeString(dir.resolve("response.json"), text);

        List<Object> bodies = List.of(text, bytes, new ByteArrayInputStream(bytes), new StringReader(text),
                new InputStreamCache(bytes), file.toFile(), file, Map.of("key", "value"), List.of("a", "b"),
                Boolean.TRUE, 42);
        for (Object body : bodies) {
            Exchange exchange = transform(body);
            assertThat(exchange.getMessage().getBody()).isSameAs(body);
            assertThat(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE)).isNull();
        }

        Exchange exchange = transform(null);
        assertThat(exchange.getMessage().getBody()).isNull();
        assertThat(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE)).isNull();
    }

    private static <T> SdkField<T> field(
            MarshallingType<? super T> type, String name, Function<Object, T> getter,
            BiConsumer<Object, T> setter) {
        return SdkField.<T> builder(type)
                .memberName(name)
                .getter(getter)
                .setter(setter)
                .traits(LocationTrait.builder()
                        .location(MarshallLocation.PAYLOAD)
                        .locationName(name)
                        .unmarshallLocationName(name)
                        .build())
                .build();
    }

    private enum Color {
        RED,
        GREEN
    }

    private static final class BinaryModel implements SdkPojo {

        private static final SdkField<SdkBytes> DATA_FIELD = field(MarshallingType.SDK_BYTES, "Data",
                model -> ((BinaryModel) model).data, (model, value) -> ((BinaryModel) model).data = value);

        private SdkBytes data = SdkBytes.fromUtf8String("abc");

        @Override
        public List<SdkField<?>> sdkFields() {
            return List.of(DATA_FIELD);
        }
    }

    private static final class CollectionModel implements SdkPojo {

        private static final SdkField<List<String>> ITEMS_FIELD = field(MarshallingType.LIST, "Items",
                model -> ((CollectionModel) model).items, (model, value) -> ((CollectionModel) model).items = value);

        private static final SdkField<Map<String, String>> LABELS_FIELD = field(MarshallingType.MAP, "Labels",
                model -> ((CollectionModel) model).labels, (model, value) -> ((CollectionModel) model).labels = value);

        private List<String> items;
        private Map<String, String> labels;

        private CollectionModel(List<String> items, Map<String, String> labels) {
            this.items = items;
            this.labels = labels;
        }

        @Override
        public List<SdkField<?>> sdkFields() {
            return List.of(ITEMS_FIELD, LABELS_FIELD);
        }
    }

    private static final class EnumModel implements SdkPojo {

        private static final SdkField<Color> COLOR_FIELD = field(MarshallingType.newType(Color.class), "Color",
                model -> ((EnumModel) model).color, (model, value) -> ((EnumModel) model).color = value);

        private Color color = Color.GREEN;

        @Override
        public List<SdkField<?>> sdkFields() {
            return List.of(COLOR_FIELD);
        }
    }

    private static final class ChildModel implements SdkPojo {

        private static final SdkField<String> NAME_FIELD = field(MarshallingType.STRING, "Name",
                model -> ((ChildModel) model).name, (model, value) -> ((ChildModel) model).name = value);

        private String name;

        private ChildModel(String name) {
            this.name = name;
        }

        @Override
        public List<SdkField<?>> sdkFields() {
            return List.of(NAME_FIELD);
        }
    }

    private static final class ParentModel implements SdkPojo {

        private static final SdkField<ChildModel> CHILD_FIELD = field(MarshallingType.SDK_POJO, "Child",
                model -> ((ParentModel) model).child, (model, value) -> ((ParentModel) model).child = value);

        private static final SdkField<List<ChildModel>> CHILDREN_FIELD = field(MarshallingType.LIST, "Children",
                model -> ((ParentModel) model).children,
                (model, value) -> ((ParentModel) model).children = value);

        private ChildModel child = new ChildModel("one");
        private List<ChildModel> children = List.of(new ChildModel("two"), new ChildModel("three"));

        @Override
        public List<SdkField<?>> sdkFields() {
            return List.of(CHILD_FIELD, CHILDREN_FIELD);
        }
    }
}
