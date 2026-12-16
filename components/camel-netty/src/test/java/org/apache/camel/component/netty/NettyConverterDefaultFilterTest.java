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
package org.apache.camel.component.netty;

import java.io.ByteArrayOutputStream;
import java.io.InvalidClassException;
import java.io.ObjectInput;
import java.io.ObjectOutputStream;
import java.net.URI;

import io.netty.buffer.ByteBuf;
import org.apache.camel.support.DeserializationFilterHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class NettyConverterDefaultFilterTest {

    @Test
    public void testDefaultFilterContainsGraphShapeLimits() {
        String filter = DeserializationFilterHelper.DEFAULT_DESERIALIZATION_FILTER;
        assertTrue(filter.contains("maxdepth="), "Expected maxdepth in filter: " + filter);
        assertTrue(filter.contains("maxrefs="), "Expected maxrefs in filter: " + filter);
        assertTrue(filter.contains("maxbytes="), "Expected maxbytes in filter: " + filter);
    }

    @Test
    public void testToObjectInputAllowsStandardJavaType() throws Exception {
        // the converter only reads the buffer: the caller releases it
        ByteBuf buf = toByteBuf("hello");
        try {
            ObjectInput oi = NettyConverter.toObjectInput(buf, null);
            assertEquals("hello", oi.readObject());
        } finally {
            buf.release();
        }
    }

    @Test
    public void testToObjectInputRejectsJavaNetClass() throws Exception {
        ByteBuf buf = toByteBuf(URI.create("http://example.com/"));
        try {
            ObjectInput oi = NettyConverter.toObjectInput(buf, null);
            assertThrows(InvalidClassException.class, oi::readObject);
        } finally {
            buf.release();
        }
    }

    private static ByteBuf toByteBuf(Object value) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(value);
        }
        return NettyConverter.toByteBuffer(baos.toByteArray());
    }
}
