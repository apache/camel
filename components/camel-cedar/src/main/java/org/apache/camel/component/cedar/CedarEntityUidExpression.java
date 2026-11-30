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
package org.apache.camel.component.cedar;

import com.cedarpolicy.value.EntityTypeName;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.ExpressionAdapter;

/** Constructs entity identifiers as data, including arbitrary quotes in a verified workload ID. */
@Metadata(label = "bean",
          description = "An expression that builds a Cedar EntityUID from a configured entity type and an identifier,"
                        + " either a constant or the String value of an exchange property. The identifier is used as data,"
                        + " so quotes or other characters in it cannot change the entity type.",
          annotations = { "interfaceName=org.apache.camel.Expression" })
@Configurer(metadataOnly = true)
public class CedarEntityUidExpression extends ExpressionAdapter {
    @Metadata(required = true,
              description = "The Cedar entity type of the UID, for example User, Action or App::Document. An invalid"
                            + " entity type name fails the start.")
    private String entityType;
    @Metadata(description = "A constant entity identifier, such as read for the read action of the entity type Action. Configure"
                            + " exactly one of id and exchangeProperty, otherwise the start fails.")
    private String id;
    @Metadata(description = "The name of the exchange property that holds the entity identifier as a String, such as"
                            + " CamelSpiffePeerId that a SpiffeSecurityPolicy sets. Configure exactly one of id and"
                            + " exchangeProperty, otherwise the start fails. When the property is missing or not a String,"
                            + " the evaluation gives the ERROR outcome. For the principal, use a property that an"
                            + " authentication step sets before this expression runs, so the caller cannot choose the"
                            + " identity.")
    private String exchangeProperty;
    private EntityTypeName parsedType;

    @Override
    public void init(CamelContext context) {
        super.init(context);
        if (entityType == null || (id == null) == (exchangeProperty == null)) {
            throw new IllegalArgumentException(
                    "CedarEntityUidExpression requires entityType and exactly one of id and exchangeProperty");
        }
        parsedType
                = EntityTypeName.parse(entityType).orElseThrow(() -> new IllegalArgumentException("Invalid Cedar entityType"));
    }

    @Override
    public Object evaluate(Exchange exchange) {
        Object identifier = id != null ? id : exchange.getProperty(exchangeProperty);
        if (!(identifier instanceof String text)) {
            throw new IllegalArgumentException("Missing String Cedar entity identifier");
        }
        return parsedType.of(text);
    }

    public String getEntityType() {
        return entityType;
    }

    public void setEntityType(String entityType) {
        this.entityType = entityType;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getExchangeProperty() {
        return exchangeProperty;
    }

    public void setExchangeProperty(String exchangeProperty) {
        this.exchangeProperty = exchangeProperty;
    }
}
