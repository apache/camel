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

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel DJL component.
 */
public interface DJLConstants {
    /**
     * The input that the model took for the prediction, set by the producer: the DJL Image or Audio, the String, the
     * QAInput, the int[] of seeds, the TimeSeriesData or, for the tabular applications, the body. The type converter
     * that turns a DetectedObject into an Image crops it from the Image in this header.
     */
    @Metadata(description = "The input that the model took for the prediction, set by the producer: the DJL Image or"
                            + " Audio, the String, the QAInput, the int[] of seeds, the TimeSeriesData or, for the tabular"
                            + " applications, the body. The type converter that turns a DetectedObject into an Image crops"
                            + " it from the Image in this header.")
    String INPUT = "CamelDjlInput";

    /**
     * The image format, such as png or jpg, that the type converter writes when it converts a DJL Image (such as the
     * result of cv/image_enhancement, or one element of the Image[] of cv/image_generation) to bytes. The conversion
     * fails without this header. With the DJL BufferedImageFactory (used when the DJL OpenCV extension is not on the
     * classpath) it is a javax.imageio format name, and the conversion fails when no ImageIO writer can encode the
     * image in that format.
     */
    @Metadata(description = "The image format, such as png or jpg, that the type converter writes when it converts a DJL"
                            + " Image (such as the result of cv/image_enhancement, or one element of the Image[] of"
                            + " cv/image_generation) to bytes. The conversion fails without this header. With the DJL"
                            + " BufferedImageFactory (used when the DJL OpenCV extension is not on the classpath) it is a"
                            + " javax.imageio format name, and the conversion fails when no ImageIO writer can encode"
                            + " the image in that format.")
    String FILE_TYPE = "CamelDjlFileType";
}
