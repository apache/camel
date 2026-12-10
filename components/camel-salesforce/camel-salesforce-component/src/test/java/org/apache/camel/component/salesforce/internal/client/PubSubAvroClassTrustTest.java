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
package org.apache.camel.component.salesforce.internal.client;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Date;
import java.util.List;

import com.sforce.eventbus.CamelEventMessage__e;
import org.apache.avro.Schema;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.DatumReader;
import org.apache.avro.io.DatumWriter;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.reflect.ReflectData;
import org.apache.avro.reflect.ReflectDatumReader;
import org.apache.avro.reflect.ReflectDatumWriter;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.util.ClassSecurityValidator;
import org.apache.avro.util.ClassSecurityValidator.ClassSecurityPredicate;
import org.apache.camel.component.salesforce.PubSubPojoEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The Avro calls of {@link PubSubApiClient}, without the org.apache.avro.SERIALIZABLE_* system properties. Isolated,
 * and the JVM-wide Avro validator restored after each test, because the tests change it.
 */
@Isolated
public class PubSubAvroClassTrustTest {

    private ClassSecurityPredicate previous;

    @BeforeEach
    public void saveGlobalValidator() {
        previous = ClassSecurityValidator.getGlobal();
    }

    @AfterEach
    public void restoreGlobalValidator() {
        ClassSecurityValidator.setGlobal(previous);
    }

    @Test
    public void publishesPojoForSchemaOfGeneratedEventClass() throws IOException {
        // what a Pub/Sub endpoint does for the classes found in com.sforce.eventbus
        PubSubAvroClassTrust.trustSpecificRecordClass(CamelEventMessage__e.class);

        PubSubPojoEvent pojo = new PubSubPojoEvent();
        pojo.setMessage__c("hello");
        pojo.setCreatedById("005000000000001");
        pojo.setCreatedDate(1L);
        byte[] bytes = write(pojo, new ReflectDatumWriter<>(CamelEventMessage__e.SCHEMA$));

        CamelEventMessage__e event = read(bytes, new SpecificDatumReader<>(CamelEventMessage__e.class));
        assertEquals("hello", event.getMessageC().toString());
    }

    @Test
    public void readsAndWritesNestedPojoClass() throws IOException {
        Schema schema = ReflectData.get().getSchema(PojoEvent.class);
        PojoEvent pojo = new PojoEvent();
        pojo.message = "hello";
        pojo.detail = new PojoDetail();
        pojo.detail.code = "A1";

        PubSubAvroClassTrust.trustReflectClass(PojoEvent.class);
        byte[] bytes = write(pojo, new ReflectDatumWriter<>(schema));
        PojoEvent read = readPojo(bytes, schema);
        assertEquals("hello", read.message);
        assertEquals("A1", read.detail.code);
    }

    @Test
    public void doesNotTrustOtherClasses() {
        PubSubAvroClassTrust.trustSpecificRecordClass(CamelEventMessage__e.class);

        assertThrows(SecurityException.class, () -> ClassSecurityValidator.validate(Untrusted.class));
    }

    @Test
    public void skipsEventClassWithoutSchema() {
        assertDoesNotThrow(() -> PubSubAvroClassTrust.trustEventClasses(List.of(NoSchema.class, CamelEventMessage__e.class)));

        assertDoesNotThrow(() -> ClassSecurityValidator.validate(CamelEventMessage__e.class));
        assertThrows(SecurityException.class, () -> ClassSecurityValidator.validate(NoSchema.class));
    }

    @Test
    public void doesNotTrustSystemClassesOfPojoFields() {
        PubSubAvroClassTrust.trustReflectClass(DatedPojo.class);

        assertDoesNotThrow(() -> ClassSecurityValidator.validate(DatedPojo.class));
        assertThrows(SecurityException.class, () -> ClassSecurityValidator.validate(Date.class));
    }

    @Test
    public void reinstallsWhenGlobalValidatorIsReplaced() {
        PubSubAvroClassTrust.trustSpecificRecordClass(CamelEventMessage__e.class);
        ClassSecurityValidator.setGlobal(ClassSecurityValidator.DEFAULT);

        PubSubAvroClassTrust.trustSpecificRecordClass(CamelEventMessage__e.class);

        assertDoesNotThrow(() -> ClassSecurityValidator.validate(CamelEventMessage__e.class));
    }

    @Test
    public void installsWhenGlobalValidatorTrustsCamelPackages() {
        // like -Dorg.apache.avro.SERIALIZABLE_PACKAGES=org.apache.camel
        ClassSecurityValidator.setGlobal(clazz -> clazz.getName().startsWith("org.apache.camel."));

        PubSubAvroClassTrust.trustSpecificRecordClass(CamelEventMessage__e.class);

        assertDoesNotThrow(() -> ClassSecurityValidator.validate(CamelEventMessage__e.class));
    }

    private static PojoEvent readPojo(byte[] bytes, Schema schema) throws IOException {
        ReflectDatumReader<PojoEvent> reader = new ReflectDatumReader<>(PojoEvent.class);
        reader.setSchema(schema);
        return read(bytes, reader);
    }

    private static <T> byte[] write(T body, DatumWriter<T> writer) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        BinaryEncoder encoder = EncoderFactory.get().directBinaryEncoder(buffer, null);
        writer.write(body, encoder);
        return buffer.toByteArray();
    }

    private static <T> T read(byte[] bytes, DatumReader<T> reader) throws IOException {
        return reader.read(null, DecoderFactory.get().directBinaryDecoder(new ByteArrayInputStream(bytes), null));
    }

    public static class PojoEvent {
        String message;
        PojoDetail detail;
    }

    public static class PojoDetail {
        String code;
    }

    public static class Untrusted {
    }

    public static class NoSchema {
    }

    public static class DatedPojo {
        Date when;
    }
}
