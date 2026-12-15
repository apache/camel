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
package org.apache.camel.component.mail;

import jakarta.mail.Message;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests that the To default derived from the username is applied lazily by
 * {@link MailConfiguration#applyUsernameToDefault()} when no to, cc or bcc recipient has been configured, and that an
 * explicit {@code to} always wins regardless of option binding order.
 * <p>
 * The default is <em>not</em> applied by {@link MailConfiguration#setUsername(String)} so that component-level username
 * settings (applied before the host is known) do not produce a bogus {@code user@null} address, and so that a bcc-only
 * or cc-only producer does not silently acquire an unwanted To recipient. The {@link MailComponent} calls
 * {@code applyUsernameToDefault()} in its {@code createEndpoint} method, after all URI options are bound and the host
 * is known.
 */
class MailConfigurationToDefaultTest {

    /**
     * When only a username is set (no explicit {@code to}), applying the default must yield {@code username@host}.
     */
    @Test
    void usernameWithoutDomainSetsToDefault() {
        MailConfiguration config = new MailConfiguration();
        config.setHost("mail.example.com");
        config.setUsername("alice");
        config.applyUsernameToDefault();

        assertEquals("alice@mail.example.com", config.getTo());
        assertEquals("alice@mail.example.com", config.getRecipients().get(Message.RecipientType.TO));
    }

    /**
     * When the username already contains a domain, it is used as-is.
     */
    @Test
    void usernameWithDomainSetsToDefaultAsIs() {
        MailConfiguration config = new MailConfiguration();
        config.setHost("mail.example.com");
        config.setUsername("alice@other.com");
        config.applyUsernameToDefault();

        assertEquals("alice@other.com", config.getTo());
    }

    /**
     * When an explicit {@code to} is set AFTER the username, it overrides the username default. This covers the URI
     * option order: username bound first, to bound second.
     */
    @Test
    void explicitToAfterUsernameOverridesDefault() {
        MailConfiguration config = new MailConfiguration();
        config.setHost("mail.example.com");
        config.setUsername("alice");
        config.setTo("bob@example.com");
        config.applyUsernameToDefault(); // must not override the explicit To

        assertEquals("bob@example.com", config.getTo());
        assertEquals("bob@example.com", config.getRecipients().get(Message.RecipientType.TO));
    }

    /**
     * When an explicit {@code to} is set BEFORE the username (the other possible option parse order), the To must still
     * be the explicitly configured value, not overridden by the username default.
     */
    @Test
    void explicitToBeforeUsernameIsNotOverriddenByDefault() {
        MailConfiguration config = new MailConfiguration();
        config.setHost("mail.example.com");
        config.setTo("bob@example.com");
        config.setUsername("alice");
        config.applyUsernameToDefault(); // must not override the explicit To

        assertEquals("bob@example.com", config.getTo(),
                "An explicit 'to' set before 'username' must not be overridden by the username default");
        assertEquals("bob@example.com", config.getRecipients().get(Message.RecipientType.TO));
    }

    /**
     * When a CC is set before the username (but no To), the username default must NOT be applied. A bcc-only or cc-only
     * producer must not silently acquire an unwanted To recipient — the lazy default only applies when no to, cc or bcc
     * recipient is configured at all.
     */
    @Test
    void usernameDefaultIsNotAppliedWhenOnlyCcIsSet() {
        MailConfiguration config = new MailConfiguration();
        config.setHost("mail.example.com");
        config.setCc("cc@example.com");
        config.setUsername("alice");
        config.applyUsernameToDefault(); // must not add To when cc is already set

        assertNull(config.getTo(),
                "Username default must not be applied when CC is already set — a cc-only producer must not gain a To");
        assertEquals("cc@example.com", config.getCc());
    }

    /**
     * When a BCC is set before the username (but no To), the username default must NOT be applied. A bcc-only producer
     * must not silently acquire a visible To recipient in the mail headers.
     */
    @Test
    void usernameDefaultIsNotAppliedWhenOnlyBccIsSet() {
        MailConfiguration config = new MailConfiguration();
        config.setHost("mail.example.com");
        config.setBcc("bcc@example.com");
        config.setUsername("alice");
        config.applyUsernameToDefault(); // must not add To when bcc is already set

        assertNull(config.getTo(),
                "Username default must not be applied when BCC is already set — a bcc-only producer must not gain a To");
        assertEquals("bcc@example.com", config.getBcc());
    }

    /**
     * No To default when no username is set.
     */
    @Test
    void noToDefaultWithoutUsername() {
        MailConfiguration config = new MailConfiguration();
        config.setHost("mail.example.com");
        config.applyUsernameToDefault();

        assertNull(config.getTo());
    }

    /**
     * Component-level username set before the host is known must not produce a bogus {@code alice@null} address. After
     * the host is set and {@code applyUsernameToDefault()} is called, the correct address is produced.
     */
    @Test
    void componentLevelUsernameDoesNotProduceNullHost() {
        MailConfiguration config = new MailConfiguration();
        // username set before host — simulates component-level configuration
        config.setUsername("alice");
        // host not known yet — no default must be applied
        assertNull(config.getTo(), "No To default must be applied before the host is known");

        // now the endpoint sets the host (via configure(URI))
        config.setHost("mail.example.com");
        config.applyUsernameToDefault();

        assertEquals("alice@mail.example.com", config.getTo(),
                "After the host is known and applyUsernameToDefault is called, the correct address must be used");
    }
}
