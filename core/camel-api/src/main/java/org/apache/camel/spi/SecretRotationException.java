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
package org.apache.camel.spi;

import org.apache.camel.RuntimeCamelException;

/**
 * Signals that a secret-rotation callback could not safely refresh its resource and that the context reload must be
 * considered failed.
 * <p>
 * Ordinary exceptions from {@link SecretRotationAware} callbacks remain advisory and are logged and ignored. This
 * exception is the opt-in signal for callbacks whose failure must be propagated to the reload strategy so that the
 * provider refresh task can retry the notification. This exception is intended to be thrown by implementations of
 * {@link SecretRotationAware} when a callback failure must make the refresh fail.
 *
 * @since 4.25
 */
public class SecretRotationException extends RuntimeCamelException {

    public SecretRotationException(String message) {
        super(message);
    }

    public SecretRotationException(String message, Throwable cause) {
        super(message, cause);
    }

}
