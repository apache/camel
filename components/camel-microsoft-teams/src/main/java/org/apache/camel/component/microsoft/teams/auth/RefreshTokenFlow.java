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
package org.apache.camel.component.microsoft.teams.auth;

import java.util.function.Function;
import java.util.function.Supplier;

import org.apache.camel.component.microsoft.teams.auth.MsalTokenProvider.Token;

/**
 * The refresh token flow. The configured refresh token is only used for the first call, and again if the silent renewal
 * fails. After the first call the account is kept, so the token cache of msal4j renews with the rotated refresh token.
 */
final class RefreshTokenFlow implements Supplier<Token> {

    record Acquired(Token token, Object account) {
    }

    private final Supplier<Acquired> fromConfiguredToken;
    private final Function<Object, Acquired> silent;
    private Object account;

    RefreshTokenFlow(Supplier<Acquired> fromConfiguredToken, Function<Object, Acquired> silent) {
        this.fromConfiguredToken = fromConfiguredToken;
        this.silent = silent;
    }

    @Override
    public Token get() {
        if (account != null) {
            try {
                Acquired acquired = silent.apply(account);
                if (acquired.account() != null) {
                    account = acquired.account();
                }
                return acquired.token();
            } catch (RuntimeException e) {
                account = null;
            }
        }
        Acquired acquired = fromConfiguredToken.get();
        account = acquired.account();
        return acquired.token();
    }
}
