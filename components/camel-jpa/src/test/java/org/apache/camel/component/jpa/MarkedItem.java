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
package org.apache.camel.component.jpa;

import java.math.BigDecimal;

/**
 * An entity that its {@link Consumed} method marks as processed instead of deleting it, mapped in marked-item-orm.xml
 * as {@link SkipLockedItem}.
 */
public class MarkedItem {
    private Long id;
    private String status = "NEW";
    private BigDecimal price = new BigDecimal("2.5");
    private Details details = new Details();

    public MarkedItem() {
    }

    public MarkedItem(Long id, String name) {
        this.id = id;
        this.details.name = name;
    }

    @Consumed
    public void done() {
        status = "DONE";
    }

    /**
     * Called after the entity is loaded: a value that the entity shows in another way than its row.
     */
    public void loaded() {
        if (details != null && details.name != null && details.name.startsWith("secret:")) {
            details.name = details.name.substring("secret:".length());
        } else if (details != null && "time".equals(details.name)) {
            details.name = "time" + System.nanoTime();
        }
    }

    public Long getId() {
        return id;
    }

    public String getStatus() {
        return status;
    }

    public String getName() {
        return details.name;
    }

    public void setName(String name) {
        details.name = name;
    }

    public static class Details {
        private String name;
    }
}
