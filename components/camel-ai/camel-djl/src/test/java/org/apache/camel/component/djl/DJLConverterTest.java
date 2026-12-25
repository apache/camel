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
package org.apache.camel.component.djl;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import ai.djl.modality.cv.Image;
import ai.djl.modality.cv.output.DetectedObjects;
import ai.djl.modality.cv.output.Rectangle;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.TypeConversionException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DJLConverterTest {

    private static final String IMAGE_RESOURCE = "/data/detect/kitten.jpg";

    // Converting from a File opens a stream internally; it must be closed (try-with-resources) so the
    // file descriptor is not leaked per conversion. The conversion must still return a valid Image.
    @Test
    void toImageFromFileReturnsImageWithoutLeakingStream() throws Exception {
        File file = new File(DJLConverterTest.class.getResource(IMAGE_RESOURCE).toURI());
        Image image = DJLConverter.toImage(file);
        assertNotNull(image);
        assertTrue(image.getWidth() > 0 && image.getHeight() > 0);
    }

    @Test
    void toImageFromPathReturnsImageWithoutLeakingStream() throws Exception {
        Path path = Path.of(DJLConverterTest.class.getResource(IMAGE_RESOURCE).toURI());
        Image image = DJLConverter.toImage(path);
        assertNotNull(image);
        assertTrue(image.getWidth() > 0 && image.getHeight() > 0);
    }

    @Test
    void toBytesWritesImageInKnownFileType() throws Exception {
        Image image = DJLConverter.toImage(Path.of(DJLConverterTest.class.getResource(IMAGE_RESOURCE).toURI()));
        try (CamelContext context = new DefaultCamelContext()) {
            Exchange exchange = new DefaultExchange(context);
            exchange.getMessage().setHeader(DJLConstants.FILE_TYPE, "png");
            byte[] bytes = DJLConverter.toBytes(image, exchange);
            assertTrue(bytes.length > 0);
        }
    }

    // javax.imageio has no writer for this format: DJL ignores the false result of ImageIO.write, so the converter
    // must fail instead of returning an empty byte array
    @Test
    void toBytesFailsForFileTypeWithoutImageWriter() throws Exception {
        Image image = DJLConverter.toImage(Path.of(DJLConverterTest.class.getResource(IMAGE_RESOURCE).toURI()));
        try (CamelContext context = new DefaultCamelContext()) {
            Exchange exchange = new DefaultExchange(context);
            exchange.getMessage().setHeader(DJLConstants.FILE_TYPE, "no-such-format");
            TypeConversionException e = assertThrows(TypeConversionException.class,
                    () -> DJLConverter.toBytes(image, exchange));
            assertTrue(e.getCause().getMessage().contains("no-such-format"), e.getCause().getMessage());
        }
    }

    // without the CamelDjlInput header there is no image to cut the detected object out of: fail with a clear
    // message instead of a NullPointerException
    @Test
    void toImageFromDetectedObjectFailsWithoutInputHeader() throws Exception {
        DetectedObjects detected = new DetectedObjects(
                List.of("cat"), List.of(0.9), List.of(new Rectangle(0, 0, 0.5, 0.5)));
        DetectedObjects.DetectedObject object = detected.item(0);
        try (CamelContext context = new DefaultCamelContext()) {
            Exchange exchange = new DefaultExchange(context);
            TypeConversionException e = assertThrows(TypeConversionException.class,
                    () -> DJLConverter.toImage(object, exchange));
            assertTrue(e.getCause().getMessage().contains(DJLConstants.INPUT), e.getCause().getMessage());
        }
    }

    @Test
    void toImageFromDetectedObjectCutsOutBoundingBox() throws Exception {
        Image image = DJLConverter.toImage(Path.of(DJLConverterTest.class.getResource(IMAGE_RESOURCE).toURI()));
        DetectedObjects detected = new DetectedObjects(
                List.of("cat"), List.of(0.9), List.of(new Rectangle(0, 0, 10, 20)));
        try (CamelContext context = new DefaultCamelContext()) {
            Exchange exchange = new DefaultExchange(context);
            exchange.getMessage().setHeader(DJLConstants.INPUT, image);
            Image sub = DJLConverter.toImage(detected.<DetectedObjects.DetectedObject> item(0), exchange);
            assertEquals(10, sub.getWidth());
            assertEquals(20, sub.getHeight());
        }
    }
}
