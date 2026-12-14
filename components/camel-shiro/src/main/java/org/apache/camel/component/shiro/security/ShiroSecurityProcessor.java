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
package org.apache.camel.component.shiro.security;

import java.util.Map;

import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelAuthorizationException;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.processor.DelegateAsyncProcessor;
import org.apache.camel.util.ObjectHelper;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.authz.Permission;
import org.apache.shiro.crypto.cipher.ByteSourceBroker;
import org.apache.shiro.lang.codec.Base64;
import org.apache.shiro.lang.util.ByteSource;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.subject.support.DelegatingSubject;
import org.apache.shiro.util.ThreadContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link Processor} that executes the authentication and authorization of the {@link Subject} accordingly to the
 * {@link ShiroSecurityPolicy}.
 */
public class ShiroSecurityProcessor extends DelegateAsyncProcessor {

    private static final Logger LOG = LoggerFactory.getLogger(ShiroSecurityProcessor.class);
    private static final String MANAGED_SUBJECT = ShiroSecurityProcessor.class.getName() + ".MANAGED_SUBJECT";
    private static final String MANAGED_EXCHANGE = ShiroSecurityProcessor.class.getName() + ".MANAGED_EXCHANGE";

    private final ShiroSecurityPolicy policy;

    public ShiroSecurityProcessor(Processor processor, ShiroSecurityPolicy policy) {
        super(processor);
        this.policy = policy;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        try {
            applySecurityPolicy(exchange);
        } catch (Exception e) {
            // exception occurred so break out
            exchange.setException(e);
            callback.done(true);
            return true;
        }

        return super.process(exchange, callback);
    }

    private void applySecurityPolicy(Exchange exchange) throws Exception {
        ByteSource encryptedToken;

        // if we have username and password as headers then use them to create a token
        String username = exchange.getIn().getHeader(ShiroSecurityConstants.SHIRO_SECURITY_USERNAME, String.class);
        String password = exchange.getIn().getHeader(ShiroSecurityConstants.SHIRO_SECURITY_PASSWORD, String.class);
        if (username != null && password != null) {
            ShiroSecurityToken token = new ShiroSecurityToken(username, password);

            // store the token as header, either as base64 or as the object as-is
            if (policy.isBase64()) {
                ByteSource bytes = ShiroSecurityHelper.encrypt(token, policy.getPassPhrase(), policy.getCipherService());
                String base64 = bytes.toBase64();
                exchange.getIn().setHeader(ShiroSecurityConstants.SHIRO_SECURITY_TOKEN, base64);
            } else {
                exchange.getIn().setHeader(ShiroSecurityConstants.SHIRO_SECURITY_TOKEN, token);
            }
            // and now remove the headers as we turned those into the token instead
            exchange.getIn().removeHeader(ShiroSecurityConstants.SHIRO_SECURITY_USERNAME);
            exchange.getIn().removeHeader(ShiroSecurityConstants.SHIRO_SECURITY_PASSWORD);
        }

        Object token = ExchangeHelper.getMandatoryHeader(exchange, ShiroSecurityConstants.SHIRO_SECURITY_TOKEN, Object.class);

        // we support the token in a number of ways
        if (token instanceof ShiroSecurityToken) {
            ShiroSecurityToken sst = (ShiroSecurityToken) token;
            encryptedToken = ShiroSecurityHelper.encrypt(sst, policy.getPassPhrase(), policy.getCipherService());
            // Remove unencrypted token + replace with an encrypted token
            exchange.getIn().removeHeader(ShiroSecurityConstants.SHIRO_SECURITY_TOKEN);
            exchange.getIn().setHeader(ShiroSecurityConstants.SHIRO_SECURITY_TOKEN, encryptedToken);
        } else if (token instanceof String) {
            String data = (String) token;
            if (policy.isBase64()) {
                byte[] bytes = Base64.decode(data);
                encryptedToken = ByteSource.Util.bytes(bytes);
            } else {
                encryptedToken = ByteSource.Util.bytes(data);
            }
        } else if (token instanceof ByteSource) {
            encryptedToken = (ByteSource) token;
        } else {
            throw new CamelExchangeException(
                    "Shiro security header " + ShiroSecurityConstants.SHIRO_SECURITY_TOKEN + " is unsupported type: "
                                             + ObjectHelper.classCanonicalName(token),
                    exchange);
        }

        ByteSourceBroker decryptedToken = policy.getCipherService().decrypt(encryptedToken.getBytes(), policy.getPassPhrase());
        ShiroSecurityToken securityToken = ShiroSecurityHelper.deserialize(decryptedToken.getClonedBytes());

        Map<Object, Object> originalResources = null;
        boolean bound = false;
        Subject currentUser = null;
        boolean success = false;

        try {
            Subject threadSubject = ThreadContext.getSubject();
            if (!policy.isAlwaysReauthenticate()
                    && threadSubject instanceof DelegatingSubject delegatingSubject
                    && policy.getSecurityManager() != null
                    && delegatingSubject.getSecurityManager() == policy.getSecurityManager()) {
                currentUser = threadSubject;
            } else {
                cleanUpManagedSubject(exchange);

                if (policy.getSecurityManager() != null) {
                    currentUser = new Subject.Builder(policy.getSecurityManager()).buildSubject();
                    // Bind the subject on the thread, and restore the previous resources afterwards. This is what
                    // SubjectThreadState does, which Shiro refuses to be used on JDK 25 or later (ScopedValues).
                    // The subject is not bound for a scope only, as it stays bound when alwaysReauthenticate=false.
                    originalResources = ThreadContext.getResources();
                    bound = true;
                    ThreadContext.remove();
                    ThreadContext.bind(currentUser);
                    ThreadContext.bind(policy.getSecurityManager());
                } else {
                    currentUser = SecurityUtils.getSubject();
                }
            }

            // Authenticate user if not authenticated
            authenticateUser(currentUser, securityToken);

            // Test whether user's role is authorized to perform functions in the permissions list
            authorizeUser(currentUser, exchange);
            success = true;
        } finally {
            if (policy.isAlwaysReauthenticate() || !success) {
                try {
                    if (currentUser != null) {
                        currentUser.logout();
                    }
                } finally {
                    ThreadContext.remove(MANAGED_SUBJECT);
                    ThreadContext.remove(MANAGED_EXCHANGE);
                    if (bound) {
                        ThreadContext.remove();
                        if (!originalResources.isEmpty()) {
                            ThreadContext.setResources(originalResources);
                        }
                    } else {
                        ThreadContext.unbindSubject();
                        ThreadContext.unbindSecurityManager();
                    }
                }
            } else {
                // When alwaysReauthenticate=false and the exchange succeeds, the subject remains bound for subsequent
                // exchanges on this thread. cleanUpManagedSubject will log it out when a different exchange arrives.
                ThreadContext.put(MANAGED_SUBJECT, currentUser);
                ThreadContext.put(MANAGED_EXCHANGE, exchange);
            }
        }
    }

    private void cleanUpManagedSubject(Exchange currentExchange) {
        Object managedExchange = ThreadContext.get(MANAGED_EXCHANGE);
        // Use reference inequality (!=) to skip cleanup during synchronous nested routing on the same exchange
        // (such as direct: routes), avoiding premature logout of the outer subject.
        if (managedExchange != null && managedExchange != currentExchange) {
            Object managed = ThreadContext.get(MANAGED_SUBJECT);
            if (managed instanceof Subject oldSubject) {
                try {
                    oldSubject.logout();
                } catch (Exception e) {
                    LOG.debug("Error logging out previous managed subject", e);
                }
            }
            ThreadContext.remove(MANAGED_SUBJECT);
            ThreadContext.remove(MANAGED_EXCHANGE);
        }
    }

    private void authenticateUser(Subject currentUser, ShiroSecurityToken securityToken) {
        // The login is not skipped when the thread-bound subject already carries the same principal name.
        // A matching username says nothing about the password presented with this exchange, and with
        // alwaysReauthenticate=false the subject is deliberately long-lived on a shared worker thread, so
        // skipping would let a wrong password through for as long as that subject stays bound.
        LOG.trace("Authenticating {} (subject currently authenticated: {})",
                securityToken.getUsername(), currentUser.isAuthenticated());

        UsernamePasswordToken token = new UsernamePasswordToken(securityToken.getUsername(), securityToken.getPassword());
        token.setRememberMe(!policy.isAlwaysReauthenticate());

        try {
            currentUser.login(token);
            LOG.debug("Current user {} successfully authenticated", currentUser.getPrincipal());
        } catch (AuthenticationException ae) {
            throw new AuthenticationException("Authentication Failed.", ae.getCause());
        }
    }

    private void authorizeUser(Subject currentUser, Exchange exchange) throws CamelAuthorizationException {
        boolean authorized = false;
        if (!policy.getPermissionsList().isEmpty()) {
            if (policy.isAllPermissionsRequired()) {
                authorized = currentUser.isPermittedAll(policy.getPermissionsList());
            } else {
                for (Permission permission : policy.getPermissionsList()) {
                    if (currentUser.isPermitted(permission)) {
                        authorized = true;
                        break;
                    }
                }
            }
        } else if (!policy.getRolesList().isEmpty()) {
            if (policy.isAllRolesRequired()) {
                authorized = currentUser.hasAllRoles(policy.getRolesList());
            } else {
                for (String role : policy.getRolesList()) {
                    if (currentUser.hasRole(role)) {
                        authorized = true;
                        break;
                    }
                }
            }
        } else {
            LOG.trace("Valid Permissions or Roles List not specified for ShiroSecurityPolicy. "
                      + "No authorization checks will be performed for current user.");
            authorized = true;
        }

        if (!authorized) {
            throw new CamelAuthorizationException(
                    "Authorization Failed. Subject's role set does "
                                                  + "not have the necessary roles or permissions to perform further processing.",
                    exchange);
        }

        LOG.debug("Current user {} is successfully authorized.", currentUser.getPrincipal());
    }

}
