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
package org.apache.camel.dataformat.zipfile;

import java.io.ByteArrayInputStream;

import net.lingala.zip4j.io.inputstream.ZipInputStream;
import net.lingala.zip4j.model.LocalFileHeader;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.EncryptionMethod;
import org.apache.camel.Exchange;
import org.apache.camel.test.spring.junit6.CamelSpringTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ClassPathXmlApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The encryption options of the zipFile data format set in the XML DSL (CAMEL-25884).
 */
public class SpringZipFileEncryptedTest extends CamelSpringTestSupport {

    @Test
    public void testXmlEncryptionOptions() throws Exception {
        byte[] zip = template.requestBodyAndHeader("direct:marshal", "hello xml", Exchange.FILE_NAME, "a.txt", byte[].class);

        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip), "xml-Pa55".toCharArray())) {
            LocalFileHeader header = zis.getNextEntry();
            assertTrue(header.isEncrypted());
            assertEquals(EncryptionMethod.AES, header.getEncryptionMethod());
            assertEquals(AesKeyStrength.KEY_STRENGTH_128, header.getAesExtraDataRecord().getAesKeyStrength());
        }
        assertEquals("hello xml", template.requestBody("direct:unmarshal", zip, String.class));
    }

    @Override
    protected ClassPathXmlApplicationContext createApplicationContext() {
        return new ClassPathXmlApplicationContext("org/apache/camel/dataformat/zipfile/SpringZipFileEncryptedTest.xml");
    }
}
