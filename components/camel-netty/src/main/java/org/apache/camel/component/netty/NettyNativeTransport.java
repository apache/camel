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

import java.util.concurrent.ThreadFactory;

import io.netty.channel.Channel;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.ServerChannel;
import io.netty.channel.epoll.Epoll;
import io.netty.channel.epoll.EpollDatagramChannel;
import io.netty.channel.epoll.EpollDomainSocketChannel;
import io.netty.channel.epoll.EpollIoHandler;
import io.netty.channel.epoll.EpollServerDomainSocketChannel;
import io.netty.channel.epoll.EpollServerSocketChannel;
import io.netty.channel.epoll.EpollSocketChannel;
import io.netty.channel.kqueue.KQueue;
import io.netty.channel.kqueue.KQueueDatagramChannel;
import io.netty.channel.kqueue.KQueueDomainSocketChannel;
import io.netty.channel.kqueue.KQueueIoHandler;
import io.netty.channel.kqueue.KQueueServerDomainSocketChannel;
import io.netty.channel.kqueue.KQueueServerSocketChannel;
import io.netty.channel.kqueue.KQueueSocketChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The single place of the component that refers to the Netty native transports (epoll on Linux, kqueue on macOS and
 * BSD).
 * <p/>
 * {@code netty-transport-native-epoll} and {@code netty-transport-native-kqueue} are optional dependencies of
 * {@code camel-netty}: a route that does not ask for a native transport runs without them. Keeping every reference to
 * {@code io.netty.channel.epoll} and {@code io.netty.channel.kqueue} in this one class is what makes that possible, as
 * loading any other class of the component then never resolves them. For the same reason every entry point below starts
 * with {@link #isKQueueAvailable()} or {@link #isEpollAvailable()}, which report a transport that is not on the
 * classpath as unavailable instead of failing with a {@link NoClassDefFoundError}.
 * <p/>
 * The references below are static on purpose: do not replace them with a lookup by name. When the transports are
 * present, an ahead-of-time compiler sees the constructor and the channel classes and needs nothing more, while
 * instantiating them by name would need the event loop group constructor, and the channel classes that Netty
 * instantiates through its {@code ReflectiveChannelFactory}, registered for reflection, which this component cannot do
 * portably.
 * <p/>
 * A reference that drifts out of this class is caught by {@code NettyNativeTransportTest}. Keep it that way: the
 * containment is also what lets a downstream runtime replace this one class to build an image without the transports.
 */
final class NettyNativeTransport {

    static final String NO_NATIVE_TRANSPORT
            = "Unable to use native transport - both Epoll and KQueue are not available";
    static final String NO_DOMAIN_SOCKET
            = "Unable to use unix domain sockets - both Epoll and KQueue are not available";

    private static final Logger LOG = LoggerFactory.getLogger(NettyNativeTransport.class);

    private NettyNativeTransport() {
    }

    /**
     * Whether a native transport can be used at all, that is whether epoll or kqueue is both on the classpath and
     * usable on this operating system.
     */
    static boolean isAvailable() {
        return isKQueueAvailable() || isEpollAvailable();
    }

    static boolean isKQueueAvailable() {
        try {
            return KQueue.isAvailable();
        } catch (LinkageError e) {
            // netty-transport-classes-kqueue is not on the classpath
            LOG.debug("The Netty KQueue transport is not available: {}", e.getMessage());
            return false;
        }
    }

    static boolean isEpollAvailable() {
        try {
            return Epoll.isAvailable();
        } catch (LinkageError e) {
            // netty-transport-classes-epoll is not on the classpath
            LOG.debug("The Netty Epoll transport is not available: {}", e.getMessage());
            return false;
        }
    }

    /**
     * An event loop group of the native transport, to be used with the channels returned by this class.
     */
    static EventLoopGroup newEventLoopGroup(int count, ThreadFactory threadFactory) {
        if (isKQueueAvailable()) {
            return new MultiThreadIoEventLoopGroup(count, threadFactory, KQueueIoHandler.newFactory());
        } else if (isEpollAvailable()) {
            return new MultiThreadIoEventLoopGroup(count, threadFactory, EpollIoHandler.newFactory());
        }
        throw new IllegalStateException(NO_NATIVE_TRANSPORT);
    }

    static Class<? extends Channel> socketChannel() {
        if (isKQueueAvailable()) {
            return KQueueSocketChannel.class;
        } else if (isEpollAvailable()) {
            return EpollSocketChannel.class;
        }
        throw new IllegalStateException(NO_NATIVE_TRANSPORT);
    }

    static Class<? extends ServerChannel> serverSocketChannel() {
        if (isKQueueAvailable()) {
            return KQueueServerSocketChannel.class;
        } else if (isEpollAvailable()) {
            return EpollServerSocketChannel.class;
        }
        throw new IllegalStateException(NO_NATIVE_TRANSPORT);
    }

    static Class<? extends Channel> datagramChannel() {
        if (isKQueueAvailable()) {
            return KQueueDatagramChannel.class;
        } else if (isEpollAvailable()) {
            return EpollDatagramChannel.class;
        }
        throw new IllegalStateException(NO_NATIVE_TRANSPORT);
    }

    static Class<? extends Channel> domainSocketChannel() {
        if (isKQueueAvailable()) {
            return KQueueDomainSocketChannel.class;
        } else if (isEpollAvailable()) {
            return EpollDomainSocketChannel.class;
        }
        throw new IllegalStateException(NO_DOMAIN_SOCKET);
    }

    static Class<? extends ServerChannel> serverDomainSocketChannel() {
        if (isKQueueAvailable()) {
            return KQueueServerDomainSocketChannel.class;
        } else if (isEpollAvailable()) {
            return EpollServerDomainSocketChannel.class;
        }
        throw new IllegalStateException(NO_DOMAIN_SOCKET);
    }
}
