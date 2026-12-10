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
package org.apache.camel.processor.keyvalue.jpa;

import java.io.Serial;
import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

/**
 * JPA entity representing a single key-value entry in the {@code CAMEL_KEYVALUE} table.
 * <p/>
 * The primary key is the {@link #getItemKey() itemKey} (a logical string key). The value is stored as it is: a
 * {@code String} as its UTF-8 text and a {@code byte[]} as it is, never with Java serialization, with its
 * {@link #getValueType() type} ({@code TEXT}, {@code BINARY} or {@code NULL}). An optional expiration timestamp
 * controls TTL semantics.
 *
 * @since 4.23
 */
@Entity
@Table(name = "CAMEL_KEYVALUE")
public class KeyValueEntry implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "ITEM_KEY", length = 512)
    private String itemKey;

    @Lob
    @Column(name = "ITEM_VALUE")
    private byte[] itemValue;

    @Column(name = "VALUE_TYPE", length = 16, nullable = false)
    private String valueType;

    @Column(name = "EXPIRES_AT", nullable = false)
    private long expiresAt;

    /**
     * Default constructor required by JPA.
     */
    public KeyValueEntry() {
    }

    /**
     * Creates a new key-value entry.
     *
     * @param itemKey   the logical key
     * @param itemValue the stored bytes of the value
     * @param valueType the type of the value: {@code TEXT}, {@code BINARY} or {@code NULL}
     * @param expiresAt the expiration timestamp in epoch milliseconds; {@code 0} means the entry never expires
     * @since           4.25
     */
    public KeyValueEntry(String itemKey, byte[] itemValue, String valueType, long expiresAt) {
        this.itemKey = itemKey;
        this.itemValue = itemValue;
        this.valueType = valueType;
        this.expiresAt = expiresAt;
    }

    public String getItemKey() {
        return itemKey;
    }

    public void setItemKey(String itemKey) {
        this.itemKey = itemKey;
    }

    public byte[] getItemValue() {
        return itemValue;
    }

    public void setItemValue(byte[] itemValue) {
        this.itemValue = itemValue;
    }

    public String getValueType() {
        return valueType;
    }

    public void setValueType(String valueType) {
        this.valueType = valueType;
    }

    public long getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(long expiresAt) {
        this.expiresAt = expiresAt;
    }

    /**
     * Returns {@code true} if this entry has a non-zero expiration time that is in the past.
     *
     * @return whether the entry is expired
     */
    public boolean isExpired() {
        return expiresAt > 0 && System.currentTimeMillis() >= expiresAt;
    }

    @Override
    public String toString() {
        return "KeyValueEntry[key=" + itemKey + ", expiresAt=" + expiresAt + "]";
    }
}
