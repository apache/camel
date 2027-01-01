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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.DataFormatException;

import net.lingala.zip4j.exception.ZipException;
import net.lingala.zip4j.io.inputstream.ZipInputStream;
import net.lingala.zip4j.io.outputstream.ZipOutputStream;
import net.lingala.zip4j.model.LocalFileHeader;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.CompressionMethod;
import net.lingala.zip4j.model.enums.EncryptionMethod;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.commons.compress.archivers.ArchiveStreamFactory;
import org.apache.commons.compress.archivers.zip.UnsupportedZipFeatureException;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Password protected zip files (CAMEL-25884): the data format must really encrypt what it writes (a zip file without
 * encryption would leak the content it is meant to protect), read what other tools encrypt, and fail loudly on a wrong
 * password or a damaged zip file instead of returning garbage, nothing or only part of the entries.
 */
public class ZipFileEncryptedDataFormatTest extends CamelTestSupport {

    private static final String PASSWORD = "s3cr3t-Pa55";
    private static final String TEXT = "The quick brown fox jumps over the lazy dog";
    private static final List<EncryptionMethod> METHODS = List.of(EncryptionMethod.AES, EncryptionMethod.ZIP_STANDARD);
    // larger than the 65557 bytes ZipEndOfArchiveCheck keeps of the end of the file, so that its ring buffer wraps
    private static final int LARGE = 300_000;

    // marshal

    @Test
    public void testMarshalDefaultsToAes256() throws Exception {
        Exchange out = template.request("direct:marshal", e -> {
            e.getIn().setHeader(Exchange.FILE_NAME, "report.txt");
            e.getIn().setBody(TEXT);
        });

        assertEquals("report.txt.zip", out.getMessage().getHeader(Exchange.FILE_NAME));
        byte[] zip = out.getMessage().getBody(byte[].class);
        List<Entry> entries = readZip(zip, PASSWORD);
        assertEquals(1, entries.size());
        Entry entry = entries.get(0);
        assertEquals("report.txt", entry.header.getFileName());
        assertTrue(entry.header.isEncrypted());
        assertEquals(EncryptionMethod.AES, entry.header.getEncryptionMethod());
        assertEquals(AesKeyStrength.KEY_STRENGTH_256, entry.header.getAesExtraDataRecord().getAesKeyStrength());
        assertEquals(TEXT, entry.content);
        // tools such as unzip and 7-Zip read the central directory, not the local headers read above
        assertCentralDirectory(zip, "report.txt");
    }

    @Test
    public void testMarshalAes128() throws Exception {
        byte[] zip = template.requestBodyAndHeader("direct:marshalAes128", TEXT, Exchange.FILE_NAME, "a.txt", byte[].class);

        Entry entry = readZip(zip, PASSWORD).get(0);
        assertEquals(EncryptionMethod.AES, entry.header.getEncryptionMethod());
        assertEquals(AesKeyStrength.KEY_STRENGTH_128, entry.header.getAesExtraDataRecord().getAesKeyStrength());
        assertEquals(TEXT, entry.content);
    }

    @Test
    public void testMarshalZipStandard() throws Exception {
        byte[] zip = template.requestBodyAndHeader("direct:marshalZipStandard", TEXT, Exchange.FILE_NAME, "a.txt",
                byte[].class);

        Entry entry = readZip(zip, PASSWORD).get(0);
        assertTrue(entry.header.isEncrypted());
        assertEquals(EncryptionMethod.ZIP_STANDARD, entry.header.getEncryptionMethod());
        assertEquals(TEXT, entry.content);
        assertCentralDirectory(zip, "a.txt");
    }

    @Test
    public void testMarshalPreservePathElements() throws Exception {
        byte[] zip = template.requestBodyAndHeader("direct:marshalPreservePath", TEXT, Exchange.FILE_NAME,
                "data/in/report.txt", byte[].class);

        List<Entry> entries = readZip(zip, PASSWORD);
        assertEquals(3, entries.size());
        assertEquals("data/", entries.get(0).header.getFileName());
        assertFalse(entries.get(0).header.isEncrypted());
        assertEquals("data/in/", entries.get(1).header.getFileName());
        assertEquals("data/in/report.txt", entries.get(2).header.getFileName());
        assertTrue(entries.get(2).header.isEncrypted());
        assertEquals(TEXT, entries.get(2).content);
        assertCentralDirectory(zip, "data/", "data/in/", "data/in/report.txt");
    }

    @Test
    public void testMarshalTwiceWithTheSameDataFormat() throws Exception {
        // the data format clears the password it hands to zip4j after each message: the next message must still be
        // encrypted with the password, not with a cleared one
        for (String name : List.of("first.txt", "second.txt")) {
            byte[] zip = template.requestBodyAndHeader("direct:marshal", TEXT, Exchange.FILE_NAME, name, byte[].class);

            Entry entry = readZip(zip, PASSWORD).get(0);
            assertEquals(name, entry.header.getFileName());
            assertEquals(TEXT, entry.content);
        }
    }

    @Test
    public void testMarshalFailureDoesNotEndTheZipFile() {
        // a body that fails while it is copied must not leave a valid zip file of the content read so far
        ZipFileDataFormat dataFormat = new ZipFileDataFormat();
        dataFormat.setPassword(PASSWORD);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Exchange exchange = exchange(null);
        exchange.getIn().setHeader(Exchange.FILE_NAME, "a.txt");
        InputStream body = new FailingInputStream(LARGE);

        IOException e = assertThrows(IOException.class, () -> dataFormat.marshal(exchange, body, out));

        assertEquals("Simulated read failure", e.getMessage());
        assertEquals(-1, lastIndexOfEndRecord(out.toByteArray()), "no end of central directory record must be written");
    }

    @Test
    public void testMarshalThenUnmarshalLargeFile() throws Exception {
        byte[] content = new byte[LARGE];
        new Random(25884).nextBytes(content);

        byte[] zip = template.requestBodyAndHeader("direct:marshal", content, Exchange.FILE_NAME, "large.bin", byte[].class);
        assertTrue(zip.length > LARGE, "the zip file must be larger than the end the check keeps");
        assertCentralDirectory(zip, "large.bin");

        assertArrayEquals(content, template.requestBody("direct:unmarshal", zip, byte[].class));
    }

    @Test
    public void testMarshalWithoutFileNameUsesMessageId() throws Exception {
        Exchange out = template.request("direct:marshal", e -> e.getIn().setBody(TEXT));

        String fileName = out.getMessage().getHeader(Exchange.FILE_NAME, String.class);
        assertTrue(fileName.endsWith(".zip"), fileName);
        Entry entry = readZip(out.getMessage().getBody(byte[].class), PASSWORD).get(0);
        assertEquals(fileName.substring(0, fileName.length() - ".zip".length()), entry.header.getFileName());
        assertTrue(entry.header.isEncrypted());
    }

    @Test
    public void testEncryptionMethodIsCaseInsensitive() throws Exception {
        ZipFileDataFormat dataFormat = new ZipFileDataFormat();
        dataFormat.setPassword(PASSWORD);
        dataFormat.setEncryptionMethod("zip_standard");

        Entry entry = readZip(marshal(dataFormat), PASSWORD).get(0);

        assertEquals(EncryptionMethod.ZIP_STANDARD, entry.header.getEncryptionMethod());
    }

    @Test
    public void testZipStandardIgnoresAesKeyStrength() throws Exception {
        ZipFileDataFormat dataFormat = new ZipFileDataFormat();
        dataFormat.setPassword(PASSWORD);
        dataFormat.setEncryptionMethod("ZIP_STANDARD");
        dataFormat.setAesKeyStrength(192);
        dataFormat.init();

        Entry entry = readZip(marshal(dataFormat), PASSWORD).get(0);

        assertEquals(EncryptionMethod.ZIP_STANDARD, entry.header.getEncryptionMethod());
        assertEquals(TEXT, entry.content);
    }

    @Test
    public void testUnsupportedEncryptionMethod() {
        ZipFileDataFormat dataFormat = new ZipFileDataFormat();
        dataFormat.setPassword(PASSWORD);
        dataFormat.setEncryptionMethod("NONE");

        // checked when the data format starts, and again before anything is written
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, dataFormat::init);
        assertEquals("Unsupported encryptionMethod: NONE. Supported values are AES and ZIP_STANDARD.", e.getMessage());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        e = assertThrows(IllegalArgumentException.class, () -> dataFormat.marshal(exchange(TEXT), TEXT, out));
        assertEquals("Unsupported encryptionMethod: NONE. Supported values are AES and ZIP_STANDARD.", e.getMessage());
        assertEquals(0, out.size(), "nothing must be written with an invalid configuration");
    }

    @Test
    public void testUnsupportedAesKeyStrength() {
        ZipFileDataFormat dataFormat = new ZipFileDataFormat();
        dataFormat.setPassword(PASSWORD);
        dataFormat.setAesKeyStrength(192);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, dataFormat::init);
        assertEquals("Unsupported aesKeyStrength: 192. Supported values are 128 and 256.", e.getMessage());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        e = assertThrows(IllegalArgumentException.class, () -> dataFormat.marshal(exchange(TEXT), TEXT, out));
        assertEquals("Unsupported aesKeyStrength: 192. Supported values are 128 and 256.", e.getMessage());
        assertEquals(0, out.size(), "nothing must be written with an invalid configuration");
    }

    @Test
    public void testEmptyPasswordOptionFailsAtStartup() throws Exception {
        // an empty password (such as a placeholder that resolves to nothing) would silently write a zip file without
        // encryption, so the route must not start
        try (CamelContext camel = new DefaultCamelContext()) {
            camel.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").marshal(dataFormat().zipFile().password("").end());
                }
            });

            Exception e = assertThrows(Exception.class, camel::start);

            IllegalArgumentException cause = ObjectHelper.getException(IllegalArgumentException.class, e);
            assertNotNull(cause, "expected an IllegalArgumentException but got " + e);
            assertEquals("The password option is empty: set a password, or remove the option to not encrypt.",
                    cause.getMessage());
        }
    }

    @Test
    public void testInvalidOptionFailsAtStartupWithoutPassword() throws Exception {
        try (CamelContext camel = new DefaultCamelContext()) {
            camel.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").marshal(dataFormat().zipFile().encryptionMethod("AES-256").end());
                }
            });

            Exception e = assertThrows(Exception.class, camel::start);

            IllegalArgumentException cause = ObjectHelper.getException(IllegalArgumentException.class, e);
            assertNotNull(cause, "expected an IllegalArgumentException but got " + e);
            assertEquals("Unsupported encryptionMethod: AES-256. Supported values are AES and ZIP_STANDARD.",
                    cause.getMessage());
        }
    }

    // unmarshal

    @Test
    public void testMarshalThenUnmarshal() throws Exception {
        byte[] zip = template.requestBodyAndHeader("direct:marshal", TEXT, Exchange.FILE_NAME, "report.txt", byte[].class);

        Exchange out = template.request("direct:unmarshal", e -> e.getIn().setBody(zip));

        assertEquals(TEXT, out.getMessage().getBody(String.class));
        assertEquals("report.txt", out.getMessage().getHeader(Exchange.FILE_NAME));
    }

    @Test
    public void testMarshalThenUnmarshalPreservePathElements() throws Exception {
        // the folder entries are skipped, as without a password
        byte[] zip = template.requestBodyAndHeader("direct:marshalPreservePath", TEXT, Exchange.FILE_NAME,
                "data/in/report.txt", byte[].class);

        Exchange out = template.request("direct:unmarshal", e -> e.getIn().setBody(zip));

        assertEquals(TEXT, out.getMessage().getBody(String.class));
        assertEquals("report.txt", out.getMessage().getHeader(Exchange.FILE_NAME));
    }

    @Test
    public void testUnmarshalAesAndZipStandard() throws Exception {
        for (EncryptionMethod method : METHODS) {
            byte[] zip = zip(method, PASSWORD, "hello.txt", TEXT);

            String body = template.requestBody("direct:unmarshal", zip, String.class);

            assertEquals(TEXT, body, "encryption method " + method);
        }
    }

    @Test
    public void testUnmarshalAes128() {
        byte[] zip = zip(EncryptionMethod.AES, AesKeyStrength.KEY_STRENGTH_128, CompressionMethod.DEFLATE, PASSWORD,
                "hello.txt", TEXT);

        assertEquals(TEXT, template.requestBody("direct:unmarshal", zip, String.class));
    }

    @Test
    public void testUnmarshalAes192WrittenBy7Zip() throws Exception {
        // zip4j cannot write AES-192, so this zip file was written with: 7zz a -tzip -p<password> -mem=AES192
        try (InputStream zip = getClass().getResourceAsStream("aes192.zip")) {
            assertEquals("Written by 7-Zip with AES-192", template.requestBody("direct:unmarshal", zip, String.class));
        }
    }

    @Test
    public void testUnmarshalAesWrongPassword() {
        byte[] zip = zip(EncryptionMethod.AES, "another-password", "hello.txt", TEXT);

        Exception e = assertThrows(CamelExecutionException.class, () -> template.requestBody("direct:unmarshal", zip));

        ZipException cause = ObjectHelper.getException(ZipException.class, e);
        assertNotNull(cause, "expected a ZipException but got " + e);
        assertEquals(ZipException.Type.WRONG_PASSWORD, cause.getType());
    }

    @Test
    public void testUnmarshalAesWrongPasswordNamesTheSource() {
        ZipException option = assertWrongPassword("direct:unmarshal",
                zip(EncryptionMethod.AES, "another-password", "hello.txt", TEXT), null);
        assertTrue(option.getMessage().startsWith("Unable to decrypt a zip entry: wrong password (from the password option)"),
                option.getMessage());

        // a stale header overrides a right option: the error must say where the wrong password came from
        ZipException header = assertWrongPassword("direct:unmarshal",
                zip(EncryptionMethod.AES, PASSWORD, "hello.txt", TEXT), "another-password");
        assertTrue(header.getMessage()
                .startsWith("Unable to decrypt a zip entry: wrong password (from the CamelZipFilePassword header)"),
                header.getMessage());
        assertFalse(header.getMessage().contains("another-password"), "the password must not be in the error");
    }

    // AES checks a wrong password with a 2-byte verifier, so about 1 in 65536 wrong passwords pass it: those, and an
    // entry whose encrypted data was changed, fail the authentication code at the end of the entry, which zip4j reports
    // as a plain IOException. AES-CTR flips the same bit in the decrypted data, so the damage is the same at each run.

    @Test
    public void testUnmarshalAesTamperedStoredEntry() {
        byte[] zip = tamperFirstEntry(zip(EncryptionMethod.AES, null, CompressionMethod.STORE, PASSWORD, "a.txt", TEXT));

        ZipException e = assertWrongPassword("direct:unmarshal", zip, null);

        assertTrue(e.getMessage().startsWith("Unable to decrypt the zip entry a.txt: wrong password"), e.getMessage());
    }

    @Test
    public void testUnmarshalAesTamperedDeflatedEntry() {
        byte[] zip = tamperFirstEntry(zip(EncryptionMethod.AES, PASSWORD, "a.txt", randomText(1, 10_000)));

        ZipException e = assertWrongPassword("direct:unmarshal", zip, null);

        assertTrue(e.getMessage().startsWith("Unable to decrypt the zip entry a.txt: wrong password"), e.getMessage());
    }

    @Test
    public void testUnmarshalAesTamperedCannotBeDecompressed() {
        // the damaged deflate data fails to decompress before the authentication code at the end of the entry is checked
        byte[] zip = tamperFirstEntry(zip(EncryptionMethod.AES, PASSWORD, "a.txt", randomText(1, 10_000)), 16 + 2, 0,
                0x06);

        ZipException e = assertWrongPassword("direct:unmarshal", zip, null);

        assertTrue(e.getMessage().startsWith("Unable to decrypt the zip entry a.txt: wrong password"), e.getMessage());
        assertNotNull(ObjectHelper.getException(DataFormatException.class, e), "expected a DataFormatException in " + e);
    }

    @Test
    public void testUnmarshalUnencryptedDamagedIsNotAWrongPassword() {
        // the same damage without encryption cannot come from the password
        byte[] zip = tamperFirstEntry(zip(null, null, "a.txt", randomText(1, 10_000)), 0, 0, 0x06);

        Exchange out = template.send("direct:unmarshalAllowUnencrypted", e -> e.getIn().setBody(zip));

        IllegalStateException cause = ObjectHelper.getException(IllegalStateException.class, out.getException());
        assertNotNull(cause, "expected an IllegalStateException but got " + out.getException());
        assertTrue(cause.getMessage().startsWith("Unable to unzip the file, it may be corrupted: "), cause.getMessage());
        assertInstanceOf(DataFormatException.class, cause.getCause().getCause());
        assertNull(ObjectHelper.getException(ZipException.class, out.getException()), "not a wrong password");
    }

    @Test
    public void testSplitAesTamperedEntry() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedMessageCount(0);

        byte[] zip = tamperFirstEntry(zip(EncryptionMethod.AES, null, CompressionMethod.STORE, PASSWORD, "a.txt", TEXT));

        ZipException e = assertWrongPassword("direct:split", zip, null);

        assertTrue(e.getMessage().startsWith("Unable to decrypt the zip entry a.txt: wrong password"), e.getMessage());
        MockEndpoint.assertIsSatisfied(context);
    }

    // ZipCrypto checks a wrong password with one byte of the decrypted encryption header, so about 2 in 256 wrong
    // passwords pass that check: they must still fail, at the end of the entry or when the garbage cannot be decompressed.
    // zip4j writes a random encryption header, so these zip files, and a wrong password that passes the check for each,
    // were found once and kept (TEXT encrypted with PASSWORD).

    @Test
    public void testUnmarshalZipStandardStoredWrongPasswordPassingTheCheck() throws Exception {
        try (InputStream zip = getClass().getResourceAsStream("zipcrypto-stored.zip")) {
            ZipException e = assertWrongPassword("direct:unmarshal", zip.readAllBytes(), "wrong-15");

            assertTrue(e.getMessage().startsWith("Unable to decrypt the zip entry hello.txt: wrong password"),
                    e.getMessage());
            assertTrue(e.getMessage().endsWith("crc verification failed for hello.txt"), e.getMessage());
        }
    }

    @Test
    public void testUnmarshalZipStandardDeflatedWrongPasswordPassingTheCheck() throws Exception {
        try (InputStream zip = getClass().getResourceAsStream("zipcrypto-deflated.zip")) {
            ZipException e = assertWrongPassword("direct:unmarshal", zip.readAllBytes(), "wrong-77");

            assertTrue(e.getMessage().startsWith("Unable to decrypt the zip entry hello.txt: wrong password"),
                    e.getMessage());
        }
    }

    @Test
    public void testUnmarshalZipStandardFixturesWithTheRightPassword() throws Exception {
        for (String fixture : List.of("zipcrypto-stored.zip", "zipcrypto-deflated.zip")) {
            try (InputStream zip = getClass().getResourceAsStream(fixture)) {
                assertEquals(TEXT, template.requestBody("direct:unmarshal", zip, String.class), fixture);
            }
        }
    }

    @Test
    public void testUnmarshalZipStandardWrittenByInfoZip() throws Exception {
        // written with: zip -P <password> -X infozip-zipcrypto.zip hello.txt. Info-ZIP writes a data descriptor, so the
        // password check byte is the one of the time, not of the checksum as in the zip files written by zip4j
        try (InputStream zip = getClass().getResourceAsStream("infozip-zipcrypto.zip")) {
            assertEquals("Written by Info-ZIP with ZipCrypto", template.requestBody("direct:unmarshal", zip, String.class));
        }
    }

    @Test
    public void testUnmarshalEncryptedWithoutPasswordFails() {
        byte[] zip = zip(EncryptionMethod.AES, PASSWORD, "hello.txt", TEXT);

        Exception e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:unmarshalNoPassword", zip));

        UnsupportedZipFeatureException cause = ObjectHelper.getException(UnsupportedZipFeatureException.class, e);
        assertNotNull(cause, "expected an UnsupportedZipFeatureException but got " + e);
        assertEquals(UnsupportedZipFeatureException.Feature.ENCRYPTION, cause.getFeature());
    }

    @Test
    public void testUnmarshalUnencryptedWithPasswordFails() {
        // with a password, a zip file written without it must not pass: anyone could have written it
        byte[] zip = zip(null, null, "hello.txt", TEXT);

        assertNotEncrypted("direct:unmarshal", zip, "hello.txt");
    }

    @Test
    public void testUnmarshalUnencryptedWithPasswordAllowed() {
        byte[] zip = zip(null, null, "hello.txt", TEXT);

        assertEquals(TEXT, template.requestBody("direct:unmarshalAllowUnencrypted", zip, String.class));
    }

    @Test
    public void testUnmarshalMoreThanOneEntry() {
        byte[] zip = zip(EncryptionMethod.AES, PASSWORD, "a.txt", "one", "b.txt", "two");

        Exception e = assertThrows(CamelExecutionException.class, () -> template.requestBody("direct:unmarshal", zip));

        IllegalStateException cause = assertInstanceOf(IllegalStateException.class, e.getCause());
        assertEquals("Zip file has more than 1 entry.", cause.getMessage());
    }

    @Test
    public void testUnmarshalMaxDecompressedSize() {
        byte[] zip = zip(EncryptionMethod.AES, PASSWORD, "hello.txt", TEXT);

        Exception e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:unmarshalLimited", zip));

        IOException cause = ObjectHelper.getException(IOException.class, e);
        assertNotNull(cause, "expected an IOException but got " + e);
        assertEquals("The InputStream entry being copied exceeds the maximum allowed size", cause.getMessage());
    }

    // damaged zip files: zip4j ends the entries without an error, where commons-compress (no password) fails

    @Test
    public void testUnmarshalNotAZipFile() {
        byte[] notZip = "<html><body>Service Unavailable</body></html>".getBytes(StandardCharsets.UTF_8);

        assertCorrupted("direct:unmarshal", notZip, "it does not end with a zip end of central directory record.");
    }

    @Test
    public void testUnmarshalDamagedSecondEntry() {
        // only one file can be read, which must not pass for a zip file of one entry
        byte[] zip = damageSecondEntry(zip(EncryptionMethod.AES, PASSWORD, "a.txt", "one", "b.txt", "two"));

        assertCorrupted("direct:unmarshal", zip, "its central directory lists 2 entries, but 1 could be read.");
    }

    @Test
    public void testUnmarshalTruncated() {
        byte[] zip = zip(EncryptionMethod.AES, PASSWORD, "a.txt", TEXT);

        assertCorrupted("direct:unmarshal", Arrays.copyOf(zip, zip.length - 10),
                "it does not end with a zip end of central directory record.");
    }

    @Test
    public void testUnmarshalEmptyBody() {
        // such as an empty file from the file or FTP consumer
        Exchange out = template.send("direct:unmarshal", e -> e.getIn().setBody(new byte[0]));

        IllegalStateException cause = ObjectHelper.getException(IllegalStateException.class, out.getException());
        assertNotNull(cause, "expected an IllegalStateException but got " + out.getException());
        assertTrue(cause.getMessage().startsWith("Unable to unzip the file, it may be corrupted"), cause.getMessage());
    }

    @Test
    public void testUnmarshalTruncatedInTheEntry() {
        byte[] zip = zip(EncryptionMethod.AES, PASSWORD, "a.txt", randomText(1, LARGE));

        Exchange out = template.send("direct:unmarshal", e -> e.getIn().setBody(Arrays.copyOf(zip, zip.length / 2)));

        IllegalStateException cause = ObjectHelper.getException(IllegalStateException.class, out.getException());
        assertNotNull(cause, "expected an IllegalStateException but got " + out.getException());
        assertTrue(cause.getMessage().startsWith("Unable to unzip the file, it may be corrupted"), cause.getMessage());
    }

    @Test
    public void testUnmarshalLargeDamagedSecondEntry() {
        // the end of the file the check keeps is no longer all of it
        byte[] zip = damageSecondEntry(
                zip(EncryptionMethod.AES, PASSWORD, "a.txt", randomText(1, LARGE), "b.txt", randomText(2, LARGE)));

        assertCorrupted("direct:unmarshal", zip, "its central directory lists 2 entries, but 1 could be read.");
    }

    @Test
    public void testUnmarshalZipFileWithComment() {
        // the end of central directory record is followed by the comment, which can contain its signature too
        String[] comments = {
                "Archived by Camel", "a fake end record PK\u0005\u0006 in the comment",
                "PK\u0005\u0006" + "x".repeat(65_000) };
        for (String comment : comments) {
            byte[] zip = withComment(zip(EncryptionMethod.AES, PASSWORD, "hello.txt", TEXT), comment);

            assertEquals(TEXT, template.requestBody("direct:unmarshal", zip, String.class), comment.substring(0, 10));
        }
    }

    @Test
    public void testUnmarshalBytesAfterTheEndRecord() {
        // as documented: with a password the end record must end the file, without one the extra bytes are ignored
        byte[] encrypted = zip(EncryptionMethod.AES, PASSWORD, "hello.txt", TEXT);
        byte[] plain = zip(null, null, "hello.txt", TEXT);
        byte[] garbage = "appended".getBytes(StandardCharsets.UTF_8);

        assertCorrupted("direct:unmarshal", concat(encrypted, garbage),
                "it does not end with a zip end of central directory record.");
        assertEquals(TEXT, template.requestBody("direct:unmarshalNoPassword", concat(plain, garbage), String.class));
    }

    @Test
    public void testUnmarshalEmptyZipFile() throws Exception {
        // as without a password: a zip file without entries cannot be unmarshalled to one file
        try (InputStream empty = getClass().getResourceAsStream("/empty.zip")) {
            Exception e = assertThrows(CamelExecutionException.class, () -> template.requestBody("direct:unmarshal", empty));

            IllegalStateException cause = assertInstanceOf(IllegalStateException.class, e.getCause());
            assertEquals("Unable to unzip the file, it may be corrupted.", cause.getMessage());
        }
    }

    @Test
    public void testUnmarshalStripsThePathOfTheEntryName() {
        // CAMEL-24293: the entry name is attacker-influenced, also when it is encrypted (the name is not)
        Exchange out = template.request("direct:unmarshal",
                e -> e.getIn().setBody(zip(EncryptionMethod.AES, PASSWORD, "../../evil.txt", TEXT)));

        assertNull(out.getException());
        assertEquals("evil.txt", out.getMessage().getHeader(Exchange.FILE_NAME));
        assertEquals(TEXT, out.getMessage().getBody(String.class));
    }

    // usingIterator

    @Test
    public void testSplitStripsThePathOfTheEntryName() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedBodiesReceived(TEXT);
        mock.expectedHeaderReceived(Exchange.FILE_NAME, "evil.txt");
        // the full name stays on its own header
        mock.expectedHeaderReceived("zipFileName", "../../evil.txt");

        template.sendBody("direct:split", zip(EncryptionMethod.AES, PASSWORD, "../../evil.txt", TEXT));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testSplitEncrypted() throws Exception {
        for (EncryptionMethod method : METHODS) {
            MockEndpoint.resetMocks(context);
            MockEndpoint mock = getMockEndpoint("mock:split");
            mock.expectedBodiesReceived("one", "two", "three");
            mock.expectedHeaderValuesReceivedInAnyOrder("zipFileName", "a.txt", "dir/b.txt", "c.txt");

            template.sendBody("direct:split", zip(method, PASSWORD, "a.txt", "one", "dir/b.txt", "two", "c.txt", "three"));

            MockEndpoint.assertIsSatisfied(context);
        }
    }

    @Test
    public void testSplitLargeEntries() throws Exception {
        String one = randomText(1, LARGE);
        String two = randomText(2, LARGE);
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedBodiesReceived(one, two);

        template.sendBody("direct:split", zip(EncryptionMethod.AES, PASSWORD, "a.txt", one, "b.txt", two));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testIteratorHasNextAfterTheEnd() throws Exception {
        // the Iterator contract: hasNext keeps answering false at the end, with or without a password
        byte[] encrypted = zip(EncryptionMethod.AES, PASSWORD, "a.txt", "one", "b.txt", "two");
        byte[] plain = zip(null, null, "a.txt", "one", "b.txt", "two");
        for (ZipIterator iterator : List.of(
                new ZipIterator(exchange(null), new ByteArrayInputStream(encrypted), PASSWORD.toCharArray()),
                new ZipIterator(exchange(null), new ByteArrayInputStream(plain)))) {
            try (iterator) {
                List<String> bodies = new ArrayList<>();
                while (iterator.hasNext()) {
                    bodies.add(content(iterator.next()));
                }

                assertEquals(List.of("one", "two"), bodies);
                assertFalse(iterator.hasNext());
                assertFalse(iterator.hasNext());
            }
        }
    }

    @Test
    public void testIteratorCloseClearsThePassword() throws Exception {
        char[] password = PASSWORD.toCharArray();
        ZipIterator iterator = new ZipIterator(
                exchange(null),
                new ByteArrayInputStream(zip(EncryptionMethod.AES, PASSWORD, "a.txt", "one")), password);
        assertEquals("one", content(iterator.next()));

        iterator.close();

        char[] cleared = new char[password.length];
        assertArrayEquals(cleared, password);
    }

    @Test
    public void testSplitSkipsFolderEntries() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedBodiesReceived("one", "two");
        mock.expectedHeaderValuesReceivedInAnyOrder("zipFileName", "a.txt", "dir/b.txt");

        template.sendBody("direct:split", zip(EncryptionMethod.AES, PASSWORD, "a.txt", "one", "dir/", "", "dir/b.txt", "two"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testSplitAllowEmptyDirectory() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedBodiesReceived("one", "", "two");
        mock.expectedHeaderValuesReceivedInAnyOrder("zipFileName", "a.txt", "dir/", "dir/b.txt");
        mock.message(1).header(Exchange.FILE_LENGTH).isEqualTo(0L);

        template.sendBody("direct:splitAllowEmptyDirectory",
                zip(EncryptionMethod.AES, PASSWORD, "a.txt", "one", "dir/", "", "dir/b.txt", "two"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testSplitUnencryptedWithPasswordFails() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedMessageCount(0);

        assertNotEncrypted("direct:split", zip(null, null, "a.txt", "one", "b.txt", "two"), "a.txt");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testSplitUnencryptedEntryAmongEncryptedFails() {
        // an entry added to an encrypted zip file without the password must not pass either (how many parts are sent
        // before depends on how far the splitter looks ahead, so it is not asserted)
        assertNotEncrypted("direct:split", mixed("a.txt", "one", "b.txt", "planted"), "b.txt");
    }

    @Test
    public void testSplitUnencryptedWithPasswordAllowed() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedBodiesReceived("one", "two");

        template.sendBody("direct:splitAllowUnencrypted", zip(null, null, "a.txt", "one", "b.txt", "two"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testSplitEmptyZipFile() throws Exception {
        // as without a password, a zip file without entries splits into nothing, without an error
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedMessageCount(0);

        try (InputStream empty = getClass().getResourceAsStream("/empty.zip")) {
            Exchange out = template.send("direct:split", e -> e.getIn().setBody(empty));
            assertNull(out.getException());
        }

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testSplitEncryptedWrongPassword() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedMessageCount(0);

        byte[] zip = zip(EncryptionMethod.AES, "another-password", "a.txt", "one", "b.txt", "two");
        Exception e = assertThrows(CamelExecutionException.class, () -> template.sendBody("direct:split", zip));

        ZipException cause = ObjectHelper.getException(ZipException.class, e);
        assertNotNull(cause, "expected a ZipException but got " + e);
        assertEquals(ZipException.Type.WRONG_PASSWORD, cause.getType());
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testSplitEncryptedMaxDecompressedSize() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedMessageCount(0);

        byte[] zip = zip(EncryptionMethod.AES, PASSWORD, "a.txt", TEXT);
        Exception e = assertThrows(CamelExecutionException.class, () -> template.sendBody("direct:splitLimited", zip));

        IOException cause = ObjectHelper.getException(IOException.class, e);
        assertNotNull(cause, "expected an IOException but got " + e);
        assertEquals("The InputStream entry being copied exceeds the maximum allowed size", cause.getMessage());
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testSplitNotAZipFile() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedMessageCount(0);

        byte[] notZip = "<html><body>Service Unavailable</body></html>".getBytes(StandardCharsets.UTF_8);
        assertCorrupted("direct:split", notZip, "it does not end with a zip end of central directory record.");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testSplitTruncatedInTheSecondEntry() {
        byte[] zip = zip(EncryptionMethod.AES, PASSWORD, "a.txt", "one", "b.txt", randomText(1, LARGE));

        Exchange out = template.send("direct:split", e -> e.getIn().setBody(Arrays.copyOf(zip, zip.length / 2)));

        IllegalStateException cause = ObjectHelper.getException(IllegalStateException.class, out.getException());
        assertNotNull(cause, "expected an IllegalStateException but got " + out.getException());
        assertTrue(cause.getMessage().startsWith("Unable to unzip the file, it may be corrupted"), cause.getMessage());
    }

    @Test
    public void testSplitDamagedSecondEntry() {
        // the split fails instead of silently ending after the first entry (how many parts are sent before depends on
        // how far the splitter looks ahead, so it is not asserted)
        byte[] zip = damageSecondEntry(zip(EncryptionMethod.AES, PASSWORD, "a.txt", "one", "b.txt", "two"));

        assertCorrupted("direct:split", zip, "its central directory lists 2 entries, but 1 could be read.");
    }

    @Test
    public void testIteratorRejectsArchiveStreamWithPassword() throws Exception {
        ZipArchiveInputStream stream = new ArchiveStreamFactory().createArchiveInputStream(ArchiveStreamFactory.ZIP,
                new ByteArrayInputStream(zip(null, null, "a.txt", "one")));
        Exchange exchange = exchange(null);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new ZipIterator(exchange, stream, PASSWORD.toCharArray()));

        assertEquals("A ZipArchiveInputStream cannot be decrypted: give the stream of the zip file with a password",
                e.getMessage());
    }

    // CamelZipFilePassword header

    @Test
    public void testPasswordHeaderEncryptsWithoutOption() throws Exception {
        Exchange out = template.request("direct:marshalNoPassword", e -> {
            e.getIn().setHeader(Exchange.FILE_NAME, "a.txt");
            e.getIn().setHeader(ZipFileConstants.PASSWORD, "header-password");
            e.getIn().setBody(TEXT);
        });

        // the password must not travel further with the message
        assertNull(out.getMessage().getHeader(ZipFileConstants.PASSWORD));
        Entry entry = readZip(out.getMessage().getBody(byte[].class), "header-password").get(0);
        assertTrue(entry.header.isEncrypted());
        assertEquals(EncryptionMethod.AES, entry.header.getEncryptionMethod());
        assertEquals(TEXT, entry.content);
    }

    @Test
    public void testPasswordHeaderDecryptsWithoutOption() {
        byte[] zip = zip(EncryptionMethod.AES, "header-password", "hello.txt", TEXT);

        Exchange out = template.request("direct:unmarshalNoPassword", e -> {
            e.getIn().setHeader(ZipFileConstants.PASSWORD, "header-password");
            e.getIn().setBody(zip);
        });

        assertEquals(TEXT, out.getMessage().getBody(String.class));
        assertNull(out.getMessage().getHeader(ZipFileConstants.PASSWORD));
    }

    @Test
    public void testPasswordHeaderOverridesOptionOnMarshal() throws Exception {
        byte[] zip = template.requestBodyAndHeaders("direct:marshal", TEXT,
                Map.of(Exchange.FILE_NAME, "a.txt", ZipFileConstants.PASSWORD, "header-password"),
                byte[].class);

        assertEquals(TEXT, readZip(zip, "header-password").get(0).content);
        IOException e = assertThrows(IOException.class, () -> readZip(zip, PASSWORD));
        assertEquals(ZipException.Type.WRONG_PASSWORD, assertInstanceOf(ZipException.class, e).getType());
    }

    @Test
    public void testPasswordHeaderOverridesOptionOnUnmarshal() {
        byte[] zip = zip(EncryptionMethod.AES, "header-password", "hello.txt", TEXT);

        Exchange out = template.request("direct:unmarshal", e -> {
            e.getIn().setHeader(ZipFileConstants.PASSWORD, "header-password");
            e.getIn().setBody(zip);
        });

        assertEquals(TEXT, out.getMessage().getBody(String.class));
        assertNull(out.getMessage().getHeader(ZipFileConstants.PASSWORD));
    }

    @Test
    public void testPasswordHeaderOnSplitIsNotCopiedToParts() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedBodiesReceived("one", "two");
        mock.message(0).header(ZipFileConstants.PASSWORD).isNull();
        mock.message(1).header(ZipFileConstants.PASSWORD).isNull();

        template.sendBodyAndHeader("direct:split", zip(EncryptionMethod.AES, "header-password", "a.txt", "one", "b.txt", "two"),
                ZipFileConstants.PASSWORD, "header-password");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testEmptyPasswordHeaderFails() {
        // an empty header must not fall back to the option or write a zip file without encryption
        Exchange out = template.request("direct:marshalNoPassword", e -> {
            e.getIn().setHeader(ZipFileConstants.PASSWORD, "");
            e.getIn().setBody(TEXT);
        });

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, out.getException());
        assertEquals("The CamelZipFilePassword header is empty.", cause.getMessage());
        assertPasswordHeaderRemoved(out);
    }

    @Test
    public void testPasswordHeaderRemovedWhenMarshalFails() {
        // the header is read first, so a failure later (here: the body cannot be read) does not hand the password to
        // the error handler. The route has no stream caching, which would read the body, and fail, before the route
        // runs the data format
        Exchange out = template.request("direct:marshalNoStreamCaching", e -> {
            e.getIn().setHeader(ZipFileConstants.PASSWORD, "header-password");
            e.getIn().setBody(new FailingInputStream());
        });

        // the failure must come after the header was read, from the body
        IOException cause = ObjectHelper.getException(IOException.class, out.getException());
        assertNotNull(cause, "expected an IOException but got " + out.getException());
        assertEquals("Simulated read failure", cause.getMessage());
        assertPasswordHeaderRemoved(out);
    }

    @Test
    public void testPasswordHeaderRemovedWhenUnmarshalFails() {
        byte[] zip = zip(EncryptionMethod.AES, PASSWORD, "hello.txt", TEXT);

        Exchange out = template.request("direct:unmarshal", e -> {
            e.getIn().setHeader(ZipFileConstants.PASSWORD, "another-password");
            e.getIn().setBody(zip);
        });

        assertNotNull(ObjectHelper.getException(ZipException.class, out.getException()));
        assertPasswordHeaderRemoved(out);
    }

    @Test
    public void testPasswordHeaderIsNotCopiedToPartsOfTheZipSplitter() throws Exception {
        // the ZipSplitter does not decrypt, but the password must not travel with the parts either
        MockEndpoint mock = getMockEndpoint("mock:split");
        mock.expectedBodiesReceived("one", "two");
        mock.message(0).header(ZipFileConstants.PASSWORD).isNull();
        mock.message(1).header(ZipFileConstants.PASSWORD).isNull();

        template.sendBodyAndHeader("direct:zipSplitter", zip(null, null, "a.txt", "one", "b.txt", "two"),
                ZipFileConstants.PASSWORD, "header-password");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testPasswordNotInToString() {
        // a password resolved for a message may end up in a log or an exception message
        ZipFileDataFormat.ZipPassword zipPassword = new ZipFileDataFormat.ZipPassword("s3cr3t-Pa55", "the password option");

        String text = zipPassword.toString();

        assertFalse(text.contains("s3cr3t-Pa55"), text);
        assertTrue(text.contains("the password option"), text);
    }

    // model

    @Test
    public void testModelCopyKeepsEncryptionOptions() {
        org.apache.camel.model.dataformat.ZipFileDataFormat model
                = new org.apache.camel.model.dataformat.ZipFileDataFormat.Builder()
                        .password("pw").encryptionMethod("ZIP_STANDARD").aesKeyStrength(128).allowUnencrypted(true)
                        .end();

        org.apache.camel.model.dataformat.ZipFileDataFormat copy = model.copyDefinition();

        assertEquals("pw", copy.getPassword());
        assertEquals("ZIP_STANDARD", copy.getEncryptionMethod());
        assertEquals("128", copy.getAesKeyStrength());
        assertEquals("true", copy.getAllowUnencrypted());
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // the password comes from a property placeholder, as it would from a vault
                getContext().getPropertiesComponent().addInitialProperty("zip.password", PASSWORD);

                from("direct:marshal")
                        .marshal(dataFormat().zipFile().password("{{zip.password}}").end());
                from("direct:marshalNoStreamCaching").noStreamCaching()
                        .marshal(dataFormat().zipFile().password("{{zip.password}}").end());
                from("direct:marshalAes128")
                        .marshal(dataFormat().zipFile().password("{{zip.password}}").aesKeyStrength(128).end());
                from("direct:marshalZipStandard")
                        .marshal(dataFormat().zipFile().password("{{zip.password}}").encryptionMethod("ZIP_STANDARD")
                                .end());
                from("direct:marshalPreservePath")
                        .marshal(dataFormat().zipFile().password("{{zip.password}}").preservePathElements(true).end());
                from("direct:marshalNoPassword")
                        .marshal().zipFile();

                from("direct:unmarshal")
                        .unmarshal(dataFormat().zipFile().password("{{zip.password}}").end());
                from("direct:unmarshalAllowUnencrypted")
                        .unmarshal(dataFormat().zipFile().password("{{zip.password}}").allowUnencrypted(true).end());
                from("direct:unmarshalNoPassword")
                        .unmarshal().zipFile();
                from("direct:unmarshalLimited")
                        .unmarshal(dataFormat().zipFile().password("{{zip.password}}").maxDecompressedSize(10).end());

                from("direct:split")
                        .unmarshal(dataFormat().zipFile().password("{{zip.password}}").usingIterator(true).end())
                        .split(body()).streaming()
                        .convertBodyTo(String.class)
                        .to("mock:split");
                from("direct:splitAllowUnencrypted")
                        .unmarshal(dataFormat().zipFile().password("{{zip.password}}").usingIterator(true)
                                .allowUnencrypted(true).end())
                        .split(body()).streaming()
                        .convertBodyTo(String.class)
                        .to("mock:split");
                from("direct:splitAllowEmptyDirectory")
                        .unmarshal(dataFormat().zipFile().password("{{zip.password}}").usingIterator(true)
                                .allowEmptyDirectory(true).end())
                        .split(body()).streaming()
                        .convertBodyTo(String.class)
                        .to("mock:split");
                from("direct:zipSplitter")
                        .split(new ZipSplitter()).streaming()
                        .convertBodyTo(String.class)
                        .to("mock:split");
                from("direct:splitLimited")
                        .unmarshal(dataFormat().zipFile().password("{{zip.password}}").usingIterator(true)
                                .maxDecompressedSize(10).end())
                        .split(body()).streaming()
                        .to("mock:split");
            }
        };
    }

    private void assertCorrupted(String endpoint, Object body, String reason) {
        Exchange out = template.send(endpoint, e -> e.getIn().setBody(body));

        IllegalStateException cause = ObjectHelper.getException(IllegalStateException.class, out.getException());
        assertNotNull(cause, "expected an IllegalStateException but got " + out.getException());
        assertEquals("Unable to unzip the file, it may be corrupted: " + reason, cause.getMessage());
    }

    private ZipException assertWrongPassword(String endpoint, byte[] zip, String headerPassword) {
        Exchange out = template.request(endpoint, e -> {
            if (headerPassword != null) {
                e.getIn().setHeader(ZipFileConstants.PASSWORD, headerPassword);
            }
            e.getIn().setBody(zip);
        });

        // the outermost one, with the context the data format adds (ObjectHelper.getException finds the innermost)
        Throwable cause = out.getException();
        while (cause != null && !(cause instanceof ZipException)) {
            cause = cause.getCause();
        }
        ZipException zipException = assertInstanceOf(ZipException.class, cause, "got " + out.getException());
        assertEquals(ZipException.Type.WRONG_PASSWORD, zipException.getType());
        return zipException;
    }

    private static String content(Message message) throws IOException {
        // a message of an iterator used without a route has no exchange to convert its body with
        try (InputStream body = message.getBody(InputStream.class)) {
            return new String(body.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void assertNotEncrypted(String endpoint, byte[] zip, String entry) {
        Exchange out = template.send(endpoint, e -> e.getIn().setBody(zip));

        IllegalStateException cause = ObjectHelper.getException(IllegalStateException.class, out.getException());
        assertNotNull(cause, "expected an IllegalStateException but got " + out.getException());
        assertEquals("The zip entry " + entry + " is not encrypted, although a password is set."
                     + " Set allowUnencrypted to true to read zip files without encryption.",
                cause.getMessage());
    }

    /**
     * A zip file of an encrypted entry, and an entry without encryption (name, content).
     */
    private static byte[] mixed(String encryptedName, String encryptedContent, String name, String content) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos, PASSWORD.toCharArray())) {
            ZipParameters parameters = new ZipParameters();
            parameters.setFileNameInZip(encryptedName);
            parameters.setEncryptFiles(true);
            parameters.setEncryptionMethod(EncryptionMethod.AES);
            zos.putNextEntry(parameters);
            zos.write(encryptedContent.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            parameters = new ZipParameters();
            parameters.setFileNameInZip(name);
            zos.putNextEntry(parameters);
            zos.write(content.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bos.toByteArray();
    }

    private static void assertPasswordHeaderRemoved(Exchange out) {
        assertNull(out.getIn().getHeader(ZipFileConstants.PASSWORD));
        assertNull(out.getMessage().getHeader(ZipFileConstants.PASSWORD));
    }

    /**
     * Reads the zip file as unzip and 7-Zip do, from its central directory: it must list the entries, with the files
     * encrypted, and end with a single end of central directory record.
     */
    private static void assertCentralDirectory(byte[] zip, String... names) throws IOException {
        try (ZipFile zipFile = ZipFile.builder().setSeekableByteChannel(new SeekableInMemoryByteChannel(zip)).get()) {
            List<ZipArchiveEntry> entries = Collections.list(zipFile.getEntriesInPhysicalOrder());
            assertEquals(List.of(names), entries.stream().map(ZipArchiveEntry::getName).toList());
            for (ZipArchiveEntry entry : entries) {
                assertEquals(!entry.isDirectory(), entry.getGeneralPurposeBit().usesEncryption(), entry.getName());
            }
        }
        int last = lastIndexOfEndRecord(zip);
        assertEquals(zip.length - 22, last, "the zip file must end with its end of central directory record");
        assertEquals(-1, lastIndexOfEndRecord(Arrays.copyOf(zip, last)), "the central directory must be written once");
    }

    private static int lastIndexOfEndRecord(byte[] zip) {
        for (int i = zip.length - 4; i >= 0; i--) {
            if (zip[i] == 'P' && zip[i + 1] == 'K' && zip[i + 2] == 5 && zip[i + 3] == 6) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Adds a comment to a zip file without one: the comment follows the end of central directory record, which holds
     * its length.
     */
    private static byte[] withComment(byte[] zip, String comment) {
        byte[] bytes = comment.getBytes(StandardCharsets.ISO_8859_1);
        byte[] answer = Arrays.copyOf(zip, zip.length + bytes.length);
        answer[zip.length - 2] = (byte) bytes.length;
        answer[zip.length - 1] = (byte) (bytes.length >> 8);
        System.arraycopy(bytes, 0, answer, zip.length, bytes.length);
        return answer;
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] answer = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, answer, first.length, second.length);
        return answer;
    }

    private static String randomText(long seed, int length) {
        Random random = new Random(seed);
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append((char) ('a' + random.nextInt(26)));
        }
        return sb.toString();
    }

    private Exchange exchange(Object body) {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(body);
        return exchange;
    }

    private byte[] marshal(ZipFileDataFormat dataFormat) throws Exception {
        Exchange exchange = exchange(TEXT);
        exchange.getIn().setHeader(Exchange.FILE_NAME, "a.txt");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        dataFormat.marshal(exchange, TEXT, out);
        return out.toByteArray();
    }

    /**
     * Breaks the signature of the second local file header, as a damaged transfer would.
     */
    private static byte[] damageSecondEntry(byte[] zip) {
        int found = 0;
        for (int i = 0; i < zip.length - 3; i++) {
            if (zip[i] == 'P' && zip[i + 1] == 'K' && zip[i + 2] == 3 && zip[i + 3] == 4 && ++found == 2) {
                zip[i + 2] = 9;
                return zip;
            }
        }
        throw new IllegalStateException("The zip file has no second entry");
    }

    /**
     * Flips a bit in the middle of the encrypted data of the first entry, an AES-256 one, as a damaged transfer or an
     * attacker would. The data follows the local file header and the 16-byte salt and 2-byte password verifier, and is
     * followed by the 10-byte authentication code.
     */
    private static byte[] tamperFirstEntry(byte[] zip) {
        return tamperFirstEntry(zip, 16 + 2, 10, 0x01);
    }

    /**
     * Flips the bits of the mask in the middle of the data of the first entry, or at its start when there is no room
     * after the given header and trailer, as a damaged transfer or an attacker would. zip4j writes the sizes in a data
     * descriptor, so the size is read from the central directory.
     *
     * @param header  the bytes before the data, such as the salt and the password verifier of AES
     * @param trailer the bytes after the data, such as the authentication code of AES, or 0 to flip the first byte
     */
    private static byte[] tamperFirstEntry(byte[] zip, int header, int trailer, int mask) {
        int nameLength = (zip[26] & 0xff) | (zip[27] & 0xff) << 8;
        int extraLength = (zip[28] & 0xff) | (zip[29] & 0xff) << 8;
        int central = -1;
        for (int i = 0; i < zip.length - 3 && central < 0; i++) {
            if (zip[i] == 'P' && zip[i + 1] == 'K' && zip[i + 2] == 1 && zip[i + 3] == 2) {
                central = i;
            }
        }
        int compressedSize = (zip[central + 20] & 0xff) | (zip[central + 21] & 0xff) << 8
                             | (zip[central + 22] & 0xff) << 16 | (zip[central + 23] & 0xff) << 24;
        int data = 30 + nameLength + extraLength + header;
        zip[data + (trailer == 0 ? 0 : (compressedSize - header - trailer) / 2)] ^= (byte) mask;
        return zip;
    }

    private static byte[] zip(EncryptionMethod method, String password, String... namesAndContents) {
        return zip(method, null, CompressionMethod.DEFLATE, password, namesAndContents);
    }

    /**
     * Creates a zip file of the given entries (name, content, name, content, ...), encrypted with the method, or not
     * encrypted when the method is null. A name that ends with / is a folder entry (its content is ignored).
     */
    private static byte[] zip(
            EncryptionMethod method, AesKeyStrength keyStrength, CompressionMethod compression, String password,
            String... namesAndContents) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = password != null
                ? new ZipOutputStream(bos, password.toCharArray()) : new ZipOutputStream(bos)) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                ZipParameters parameters = new ZipParameters();
                parameters.setFileNameInZip(namesAndContents[i]);
                if (namesAndContents[i].endsWith("/")) {
                    zos.putNextEntry(parameters);
                    zos.closeEntry();
                    continue;
                }
                byte[] content = namesAndContents[i + 1].getBytes(StandardCharsets.UTF_8);
                parameters.setCompressionMethod(compression);
                parameters.setEntrySize(content.length);
                if (method != null) {
                    parameters.setEncryptFiles(true);
                    parameters.setEncryptionMethod(method);
                    if (keyStrength != null) {
                        parameters.setAesKeyStrength(keyStrength);
                    }
                }
                zos.putNextEntry(parameters);
                zos.write(content);
                zos.closeEntry();
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bos.toByteArray();
    }

    private static List<Entry> readZip(byte[] zip, String password) throws IOException {
        List<Entry> answer = new ArrayList<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip), password.toCharArray())) {
            LocalFileHeader header;
            while ((header = zis.getNextEntry()) != null) {
                answer.add(new Entry(header, new String(zis.readAllBytes(), StandardCharsets.UTF_8)));
            }
        }
        return answer;
    }

    private record Entry(LocalFileHeader header, String content) {
    }

    /**
     * Fails after the given number of bytes.
     */
    private static final class FailingInputStream extends InputStream {
        private int remaining;

        FailingInputStream() {
            this(0);
        }

        FailingInputStream(int size) {
            this.remaining = size;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) {
                throw new IOException("Simulated read failure");
            }
            remaining--;
            return 'x';
        }
    }
}
