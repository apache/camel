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
package org.apache.camel.component.ehcache;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelExchangeException;
import org.apache.camel.Message;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.spi.InvokeOnHeader;
import org.apache.camel.support.HeaderSelectorProducer;
import org.ehcache.Cache;

public class EhcacheProducer extends HeaderSelectorProducer {
    private final EhcacheConfiguration configuration;
    private final EhcacheManager manager;
    private final String cacheName;
    private final Class<?> keyType;
    private final Class<?> valueType;
    // taken when the producer starts: the manager closes its caches when nothing uses it any more, and a restart of
    // the producer then needs the cache the manager has again
    private volatile Cache cache;
    // whether this producer holds a reference on the manager, so that only a producer that started releases it
    private volatile boolean retained;

    public EhcacheProducer(EhcacheEndpoint endpoint, String cacheName, EhcacheConfiguration configuration) throws Exception {
        super(endpoint, EhcacheConstants.ACTION, configuration::getAction);

        this.configuration = configuration;
        this.manager = endpoint.getManager();
        this.cacheName = cacheName;

        Class<?> kt = null;
        if (configuration.getKeyType() != null) {
            kt = getEndpoint().getCamelContext().getClassResolver().resolveClass(configuration.getKeyType());
        }
        Class<?> vt = null;
        if (configuration.getValueType() != null) {
            vt = getEndpoint().getCamelContext().getClassResolver().resolveClass(configuration.getValueType());
        }
        this.keyType = kt;
        this.valueType = vt;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        // the cache manager (and its caches) are kept while the producer uses them, also when the endpoint is stopped
        // because another route that uses it is removed
        manager.incRef();
        retained = true;
        // after the reference, which opens the manager again if it was closed
        cache = manager.getCache(cacheName, keyType, valueType, configuration);
    }

    @Override
    protected void doStop() throws Exception {
        if (retained) {
            retained = false;
            manager.decRef();
        }
        super.doStop();
    }

    // ****************************
    // Handlers
    // ****************************

    @InvokeOnHeader(EhcacheConstants.ACTION_CLEAR)
    public void onClear(Message message) {
        cache.clear();

        setResult(message, true, null, null);
    }

    @InvokeOnHeader(EhcacheConstants.ACTION_PUT)
    public void onPut(Message message) throws Exception {
        cache.put(getKey(message), getValue(message, valueType()));

        setResult(message, true, null, null);
    }

    @InvokeOnHeader(EhcacheConstants.ACTION_PUT_ALL)
    public void onPutAll(Message message) throws Exception {
        Map<?, ?> map = (Map<?, ?>) getValue(message, Map.class);
        if (keyType() != Object.class || valueType() != Object.class) {
            // the entries are converted to the types of the cache, like the key and value of PUT
            Map<Object, Object> converted = new LinkedHashMap<>(map.size());
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                converted.put(convert(message, keyType(), entry.getKey()), convert(message, valueType(), entry.getValue()));
            }
            map = converted;
        }
        cache.putAll(map);

        setResult(message, true, null, null);
    }

    @InvokeOnHeader(EhcacheConstants.ACTION_PUT_IF_ABSENT)
    public void onPutIfAbsent(Message message) throws Exception {
        Object oldValue = cache.putIfAbsent(getKey(message), getValue(message, valueType()));

        // the value is stored only when the key had no value
        setResult(message, oldValue == null, null, oldValue);
    }

    @InvokeOnHeader(EhcacheConstants.ACTION_GET)
    public void onGet(Message message) throws Exception {
        Object result = cache.get(getKey(message));

        setResult(message, true, result, null);
    }

    @InvokeOnHeader(EhcacheConstants.ACTION_GET_ALL)
    public void onGetAll(Message message) throws Exception {
        Object result = cache.getAll(getKeys(message));

        setResult(message, true, result, null);
    }

    @InvokeOnHeader(EhcacheConstants.ACTION_REMOVE)
    public void onRemove(Message message) throws Exception {
        boolean success = true;
        Object valueToReplace = getOldValue(message);
        if (valueToReplace == null) {
            cache.remove(getKey(message));
        } else {
            success = cache.remove(getKey(message), valueToReplace);
        }

        setResult(message, success, null, null);
    }

    @InvokeOnHeader(EhcacheConstants.ACTION_REMOVE_ALL)
    public void onRemoveAll(Message message) throws Exception {
        cache.removeAll(getKeys(message));

        setResult(message, true, null, null);
    }

    @InvokeOnHeader(EhcacheConstants.ACTION_REPLACE)
    public void onReplace(Message message) throws Exception {
        boolean success;
        Object oldValue = null;
        Object value = getValue(message, valueType());
        Object valueToReplace = getOldValue(message);

        if (valueToReplace == null) {
            oldValue = cache.replace(getKey(message), value);
            // the value is replaced only when the key had a value
            success = oldValue != null;
        } else {
            success = cache.replace(getKey(message), valueToReplace, value);
        }

        setResult(message, success, null, oldValue);
    }

    // ****************************
    // Helpers
    // ****************************

    private Class<?> keyType() {
        return cache.getRuntimeConfiguration().getKeyType();
    }

    private Class<?> valueType() {
        return cache.getRuntimeConfiguration().getValueType();
    }

    /**
     * Converts the value to the given type of the cache, so that a typed cache accepts it. A value of an untyped
     * (Object) cache, or a value that already has the type, is used as it is.
     */
    private static Object convert(final Message message, final Class<?> type, final Object value)
            throws NoTypeConversionAvailableException {
        if (value == null || type == null || type == Object.class || type.isInstance(value)) {
            return value;
        }
        return message.getExchange().getContext().getTypeConverter().mandatoryConvertTo(type, message.getExchange(), value);
    }

    private Object getKey(final Message message) throws Exception {
        Object value = message.getHeader(EhcacheConstants.KEY);
        if (value == null) {
            value = configuration.getKey();
        }

        if (value == null) {
            throw new CamelExchangeException(
                    "No value provided in header or as default value (" + EhcacheConstants.KEY + ")",
                    message.getExchange());
        }

        return convert(message, keyType(), value);
    }

    private Set<?> getKeys(final Message message) throws Exception {
        Set<?> keys = message.getHeader(EhcacheConstants.KEYS, Collections::emptySet, Set.class);
        if (keyType() == Object.class) {
            return keys;
        }
        Set<Object> converted = new LinkedHashSet<>(keys.size());
        for (Object key : keys) {
            converted.add(convert(message, keyType(), key));
        }
        return converted;
    }

    private Object getOldValue(final Message message) throws Exception {
        return convert(message, valueType(), message.getHeader(EhcacheConstants.OLD_VALUE));
    }

    private Object getValue(final Message message, final Class<?> type) throws Exception {
        Object value = message.getHeader(EhcacheConstants.VALUE);
        if (value != null) {
            value = convert(message, type, value);
        } else if (type != Object.class) {
            value = message.getBody(type);
        } else {
            value = message.getBody();
        }

        if (value == null) {
            throw new CamelExchangeException(
                    "No value provided in header or body (" + EhcacheConstants.VALUE + ")",
                    message.getExchange());
        }

        return value;
    }

    private void setResult(Message message, boolean success, Object result, Object oldValue) {
        message.setHeader(EhcacheConstants.ACTION_SUCCEEDED, success);
        message.setHeader(EhcacheConstants.ACTION_HAS_RESULT, oldValue != null || result != null);

        if (oldValue != null) {
            message.setHeader(EhcacheConstants.OLD_VALUE, oldValue);
        }
        if (result != null) {
            message.setBody(result);
        }
    }
}
