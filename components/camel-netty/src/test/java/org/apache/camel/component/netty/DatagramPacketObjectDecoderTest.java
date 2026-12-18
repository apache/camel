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
package org.apache.camel.component.netty;

import java.io.InvalidClassException;
import java.net.InetSocketAddress;
import java.net.URI;

import io.netty.buffer.ByteBuf;
import io.netty.channel.AddressedEnvelope;
import io.netty.channel.DefaultAddressedEnvelope;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.serialization.ClassResolvers;
import org.apache.camel.component.netty.codec.DatagramPacketObjectDecoder;
import org.apache.camel.component.netty.codec.ObjectEncoder;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link DatagramPacketObjectDecoder} delegates to the object decoder, so every constructor must keep the JEP-290
 * filter and keep the sender and the recipient of the datagram.
 */
class DatagramPacketObjectDecoderTest {

    private static final InetSocketAddress SENDER = InetSocketAddress.createUnresolved("sender.example", 5000);
    private static final InetSocketAddress RECIPIENT = InetSocketAddress.createUnresolved("recipient.example", 5001);

    @Test
    void classLoaderConstructorDecodesAndKeepsTheAddresses() {
        EmbeddedChannel channel = new EmbeddedChannel(new DatagramPacketObjectDecoder(getClass().getClassLoader()));

        assertThat(channel.writeInbound(datagram("hello udp"))).isTrue();

        AddressedEnvelope<Object, InetSocketAddress> decoded = channel.readInbound();
        assertThat(decoded.content()).isEqualTo("hello udp");
        assertThat(decoded.sender()).isEqualTo(SENDER);
        assertThat(decoded.recipient()).isEqualTo(RECIPIENT);
        channel.finish();
    }

    @Test
    void classLoaderConstructorRejectsClassOutsideDefaultAllowList() {
        EmbeddedChannel channel = new EmbeddedChannel(new DatagramPacketObjectDecoder(getClass().getClassLoader()));

        assertDenied(channel, datagram(URI.create("http://example.com/")));
    }

    @Test
    void explicitFilterCanAllowOtherwiseDeniedClass() {
        EmbeddedChannel channel
                = new EmbeddedChannel(new DatagramPacketObjectDecoder(getClass().getClassLoader(), "java.**;!*"));

        assertThat(channel.writeInbound(datagram(URI.create("http://example.com/")))).isTrue();

        AddressedEnvelope<Object, InetSocketAddress> decoded = channel.readInbound();
        assertThat(decoded.content()).isEqualTo(URI.create("http://example.com/"));
        channel.finish();
    }

    @Test
    @SuppressWarnings("deprecation")
    void deprecatedClassResolverConstructorStillAppliesTheFilter() {
        EmbeddedChannel allowed
                = new EmbeddedChannel(new DatagramPacketObjectDecoder(ClassResolvers.weakCachingResolver(null)));
        assertThat(allowed.writeInbound(datagram("hello udp"))).isTrue();
        AddressedEnvelope<Object, InetSocketAddress> decoded = allowed.readInbound();
        assertThat(decoded.content()).isEqualTo("hello udp");
        allowed.finish();

        EmbeddedChannel denied
                = new EmbeddedChannel(new DatagramPacketObjectDecoder(ClassResolvers.weakCachingResolver(null)));
        assertDenied(denied, datagram(URI.create("http://example.com/")));
    }

    private static void assertDenied(EmbeddedChannel channel, AddressedEnvelope<ByteBuf, InetSocketAddress> datagram) {
        assertThatThrownBy(() -> channel.writeInbound(datagram))
                .isInstanceOf(DecoderException.class)
                .hasRootCauseInstanceOf(InvalidClassException.class);
        channel.finishAndReleaseAll();
    }

    private static AddressedEnvelope<ByteBuf, InetSocketAddress> datagram(Object value) {
        EmbeddedChannel encoder = new EmbeddedChannel(new ObjectEncoder());
        assertThat(encoder.writeOutbound(value)).isTrue();
        ByteBuf frame = encoder.readOutbound();
        encoder.finish();
        return new DefaultAddressedEnvelope<>(frame, RECIPIENT, SENDER);
    }
}
