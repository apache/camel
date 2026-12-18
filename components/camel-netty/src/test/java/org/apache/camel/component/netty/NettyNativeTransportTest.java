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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadFactory;
import java.util.stream.Stream;

import io.netty.channel.EventLoopGroup;
import io.netty.channel.IoEventLoop;
import io.netty.channel.IoHandle;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.epoll.EpollIoHandle;
import io.netty.channel.kqueue.KQueueIoHandle;
import io.netty.channel.nio.NioIoHandle;
import io.netty.util.concurrent.DefaultThreadFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The Netty native transports (epoll, kqueue) are optional dependencies of camel-netty. These tests check that the
 * component really runs without them, and that asking for one anyway fails with the error message that names what is
 * missing instead of a {@link NoClassDefFoundError}.
 */
public class NettyNativeTransportTest {

    private static final String EPOLL_PACKAGE = "io.netty.channel.epoll.";
    private static final String KQUEUE_PACKAGE = "io.netty.channel.kqueue.";

    /**
     * The whole scheme rests on this: as long as no other class of the component refers to epoll or kqueue, loading the
     * component never resolves them.
     */
    @Test
    public void onlyNettyNativeTransportRefersToTheNativeTransports() throws Exception {
        Path classes = Path.of(NettyProducer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        assertTrue(Files.isDirectory(classes), "Expected the compiled classes in a directory, but got " + classes);
        Path allowed = classes.resolve(NettyNativeTransport.class.getName().replace('.', '/') + ".class");
        // self check: the scan below only means something if it does spot the one class that is allowed to refer
        assertTrue(refersToANativeTransport(allowed), "The scan no longer recognizes a reference to a native transport");

        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(classes)) {
            files.filter(p -> p.getFileName().toString().endsWith(".class"))
                    .filter(p -> !p.equals(allowed))
                    .filter(NettyNativeTransportTest::refersToANativeTransport)
                    .map(classes::relativize)
                    .map(Path::toString)
                    .forEach(offenders::add);
        }
        assertEquals(List.of(), offenders,
                "Only " + NettyNativeTransport.class.getName() + " may refer to " + EPOLL_PACKAGE + " or "
                                           + KQUEUE_PACKAGE
                                           + ", otherwise camel-netty no longer runs without those optional jars");
    }

    @Test
    public void buildsKQueueEventLoopsWhenKQueueIsAvailable() {
        assumeTrue(NettyNativeTransport.isKQueueAvailable(), "kqueue is not available on this platform");

        assertNativeEventLoopGroup(KQueueIoHandle.class);
    }

    @Test
    public void buildsEpollEventLoopsWhenEpollIsAvailable() {
        assumeTrue(!NettyNativeTransport.isKQueueAvailable() && NettyNativeTransport.isEpollAvailable(),
                "epoll is not available on this platform, or kqueue is used instead");

        assertNativeEventLoopGroup(EpollIoHandle.class);
    }

    private static void assertNativeEventLoopGroup(Class<? extends IoHandle> handle) {
        EventLoopGroup group = NettyNativeTransport.newEventLoopGroup(1, new DefaultThreadFactory("native-test"));
        try {
            assertInstanceOf(MultiThreadIoEventLoopGroup.class, group);
            assertTrue(assertInstanceOf(IoEventLoop.class, group.next()).isCompatible(handle));
        } finally {
            group.shutdownGracefully();
        }
    }

    @Test
    public void reportsTheNativeTransportsAsUnavailableWhenTheyAreAbsent() throws Exception {
        Class<?> transport = loadNativeTransportWithout(EPOLL_PACKAGE, KQUEUE_PACKAGE);

        assertFalse((Boolean) invoke(transport, "isEpollAvailable"));
        assertFalse((Boolean) invoke(transport, "isKQueueAvailable"));
        assertFalse((Boolean) invoke(transport, "isAvailable"));
    }

    @Test
    public void explainsWhatIsMissingWhenANativeTransportIsAskedForButAbsent() throws Exception {
        Class<?> transport = loadNativeTransportWithout(EPOLL_PACKAGE, KQUEUE_PACKAGE);

        for (String method : List.of("socketChannel", "serverSocketChannel", "datagramChannel")) {
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> invoke(transport, method),
                    method + " should have failed");
            assertEquals(NettyNativeTransport.NO_NATIVE_TRANSPORT, e.getMessage());
        }
        for (String method : List.of("domainSocketChannel", "serverDomainSocketChannel")) {
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> invoke(transport, method),
                    method + " should have failed");
            assertEquals(NettyNativeTransport.NO_DOMAIN_SOCKET, e.getMessage());
        }

        Method newEventLoopGroup = transport.getDeclaredMethod("newEventLoopGroup", int.class, ThreadFactory.class);
        newEventLoopGroup.setAccessible(true);
        InvocationTargetException wrapped = assertThrows(InvocationTargetException.class,
                () -> newEventLoopGroup.invoke(null, 1, null));
        IllegalStateException cause = assertInstanceOf(IllegalStateException.class, wrapped.getCause());
        assertEquals(NettyNativeTransport.NO_NATIVE_TRANSPORT, cause.getMessage());
    }

    /**
     * The jars of the other operating system are the common case: a Linux deployment that only adds epoll must still
     * get epoll, and not the "not available" error, now that the kqueue selection comes first.
     */
    @Test
    public void usesEpollWhenOnlyKQueueIsAbsent() throws Exception {
        Class<?> transport = loadNativeTransportWithout(KQUEUE_PACKAGE);

        assertFalse((Boolean) invoke(transport, "isKQueueAvailable"));
        assumeTrue((Boolean) invoke(transport, "isEpollAvailable"), "epoll is not available on this machine");

        assertEquals(EPOLL_PACKAGE + "EpollSocketChannel", ((Class<?>) invoke(transport, "socketChannel")).getName());
        assertEquals(EPOLL_PACKAGE + "EpollServerSocketChannel",
                ((Class<?>) invoke(transport, "serverSocketChannel")).getName());
        assertEquals(EPOLL_PACKAGE + "EpollDatagramChannel",
                ((Class<?>) invoke(transport, "datagramChannel")).getName());
        assertEquals(EPOLL_PACKAGE + "EpollDomainSocketChannel",
                ((Class<?>) invoke(transport, "domainSocketChannel")).getName());
        assertEquals(EPOLL_PACKAGE + "EpollServerDomainSocketChannel",
                ((Class<?>) invoke(transport, "serverDomainSocketChannel")).getName());
    }

    @Test
    public void buildsNioEventLoopsWhenTheNativeTransportsAreAbsent() throws Exception {
        ClassLoader loader = new HidingClassLoader(EPOLL_PACKAGE, KQUEUE_PACKAGE);

        assertNioEventLoopGroup(loader.loadClass(NettyWorkerPoolBuilder.class.getName()), "withWorkerCount");
        assertNioEventLoopGroup(loader.loadClass(NettyServerBossPoolBuilder.class.getName()), "withBossCount");
    }

    private static void assertNioEventLoopGroup(Class<?> builderClass, String countSetter) throws Exception {
        Object builder = builderClass.getConstructor().newInstance();
        builderClass.getMethod(countSetter, int.class).invoke(builder, 1);
        builderClass.getMethod("withNativeTransport", boolean.class).invoke(builder, false);

        EventLoopGroup group = (EventLoopGroup) builderClass.getMethod("build").invoke(builder);
        try {
            assertInstanceOf(MultiThreadIoEventLoopGroup.class, group);
            // the NIO handler, not a native one, drives the loops
            assertTrue(assertInstanceOf(IoEventLoop.class, group.next()).isCompatible(NioIoHandle.class));
        } finally {
            group.shutdownGracefully();
        }
    }

    private static boolean refersToANativeTransport(Path classFile) {
        byte[] bytecode;
        try {
            bytecode = Files.readAllBytes(classFile);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String constantPool = new String(bytecode, StandardCharsets.ISO_8859_1);
        return Stream.of(EPOLL_PACKAGE, KQUEUE_PACKAGE)
                .anyMatch(pkg -> constantPool.contains(pkg) || constantPool.contains(pkg.replace('.', '/')));
    }

    private static Class<?> loadNativeTransportWithout(String... hiddenPackages) throws ClassNotFoundException {
        return new HidingClassLoader(hiddenPackages).loadClass(NettyNativeTransport.class.getName());
    }

    private static Object invoke(Class<?> type, String method) {
        try {
            Method m = type.getDeclaredMethod(method);
            m.setAccessible(true);
            return m.invoke(null);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Loads the classes of the component again, this time without the given Netty packages. Everything else still comes
     * from the class loader of the test, so a class that is loaded here and refers to one of the hidden packages fails
     * exactly as it would in a deployment without those jars.
     */
    private static final class HidingClassLoader extends ClassLoader {

        private final String[] hiddenPackages;

        private HidingClassLoader(String... hiddenPackages) {
            super(NettyNativeTransportTest.class.getClassLoader());
            this.hiddenPackages = hiddenPackages;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            for (String hidden : hiddenPackages) {
                if (name.startsWith(hidden)) {
                    throw new ClassNotFoundException(name + " is hidden by " + getClass().getName());
                }
            }
            if (!name.startsWith("org.apache.camel.component.netty.")) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    byte[] bytecode = readBytecode(name);
                    loaded = defineClass(name, bytecode, 0, bytecode.length);
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }

        private byte[] readBytecode(String name) throws ClassNotFoundException {
            String resource = name.replace('.', '/') + ".class";
            try (InputStream in = getParent().getResourceAsStream(resource)) {
                if (in == null) {
                    throw new ClassNotFoundException(name);
                }
                return in.readAllBytes();
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }
    }
}
