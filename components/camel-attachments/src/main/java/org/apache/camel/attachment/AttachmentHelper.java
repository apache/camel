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
package org.apache.camel.attachment;

/**
 * Helper methods for components that bind attachments.
 */
public final class AttachmentHelper {

    private AttachmentHelper() {
    }

    /**
     * Gets a name that no attachment of the message has yet, so that adding an attachment does not replace another one.
     *
     * @param  message the message with the attachments that are already bound
     * @param  name    the wanted name, such as the form field name of an uploaded file
     * @return         the name when it is free, otherwise the first free one of name[1], name[2] and so on
     * @since          4.25
     */
    public static String uniqueAttachmentName(AttachmentMessage message, String name) {
        String answer = name;
        for (int i = 1; message.getAttachmentObject(answer) != null; i++) {
            answer = name + "[" + i + "]";
        }
        return answer;
    }
}
