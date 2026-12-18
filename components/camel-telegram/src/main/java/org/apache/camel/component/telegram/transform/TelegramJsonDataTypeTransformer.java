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
package org.apache.camel.component.telegram.transform;

import com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.component.telegram.model.Update;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.MimeType;
import org.apache.camel.spi.Transformer;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Transforms Telegram payloads to JSON strings. A body of the Telegram model (a class of the package
 * {@code org.apache.camel.component.telegram.model} or one of its sub packages, such as {@code IncomingMessage},
 * {@code IncomingCallbackQuery}, {@code IncomingInlineQuery}, {@code Update} or {@code PreCheckoutQuery}) is serialized
 * with Jackson from its fields, using the field names of the Telegram Bot API and leaving out the fields that are not
 * set. For an incoming update ({@code Update}, {@code IncomingMessage}, ...) the JSON has the field names and the
 * structure of the Telegram Bot API. A {@code MessageResult} that the producer leaves in the body keeps the structure
 * of the Camel model: the sent message is in the {@code message} field, next to {@code ok} and {@code result}. A
 * {@link String} or {@code byte[]} body passes through unchanged.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "telegram:application-json",
                     description = "Transforms Telegram model payloads to JSON")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.POJO },
                                     description = "A Telegram model object, such as IncomingMessage, IncomingCallbackQuery"
                                                   + " or IncomingInlineQuery, a String or a byte array"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json"))
public class TelegramJsonDataTypeTransformer extends Transformer {

    private static final String MODEL_PACKAGE = Update.class.getPackageName();

    // serialize the fields only: some getters of the model do not match the name of their field (such as isBot() of
    // the is_bot field), and would add the same value a second time under another name
    private static final ObjectMapper MAPPER = JsonMapper.builderWithJackson2Defaults()
            .changeDefaultPropertyInclusion(incl -> incl.withValueInclusion(JsonInclude.Include.NON_NULL))
            .changeDefaultVisibility(vc -> vc.withFieldVisibility(Visibility.ANY)
                    .withGetterVisibility(Visibility.NONE)
                    .withIsGetterVisibility(Visibility.NONE))
            .build();

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        Object body = message.getBody();

        // a String or byte[] body, or a body that is not of the Telegram model, passes through unchanged
        if (body == null || !isTelegramModel(body)) {
            return;
        }

        message.setBody(MAPPER.writeValueAsString(body));
        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }

    private static boolean isTelegramModel(Object body) {
        String packageName = body.getClass().getPackageName();
        return packageName.equals(MODEL_PACKAGE) || packageName.startsWith(MODEL_PACKAGE + ".");
    }
}
