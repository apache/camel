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
package org.apache.camel.component.discord.client;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * A small WebSocket server for tests, on a free port of the loopback interface. It accepts any number of connections,
 * and gives the test each of them as a {@link Peer}.
 */
public final class RawWebSocketServer implements AutoCloseable {

    private static final String ACCEPT_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int CONTINUATION = 0;
    private static final int TEXT = 1;
    private static final int CLOSE = 8;
    private static final int FIN = 0x80;
    private static final long WAIT_SECONDS = 20;

    private final ServerSocket server;
    private final BlockingQueue<Peer> peers = new LinkedBlockingQueue<>();
    private final List<Peer> all = new CopyOnWriteArrayList<>();
    private final Thread acceptor;
    private volatile String greeting;
    private volatile boolean answersClose = true;
    private volatile boolean readsAtOnce = true;
    private volatile boolean rejects;

    public RawWebSocketServer() throws IOException {
        server = new ServerSocket();
        // small, so that a client that is not being read soon has to wait
        server.setReceiveBufferSize(64 * 1024);
        server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        acceptor = start(this::acceptConnections);
    }

    public URI uri() {
        return URI.create("ws://" + server.getInetAddress().getHostAddress() + ":" + server.getLocalPort() + "/");
    }

    /** Sends this message with the answer to the handshake, in the same write. */
    public void greet(String message) {
        greeting = message;
    }

    /** Stops answering close frames, so that a close started by the client never finishes. */
    public void ignoreClose() {
        answersClose = false;
    }

    /**
     * Reads nothing from the following connections until {@link Peer#startReading()}, so that their sends stay pending.
     */
    public void holdReading() {
        readsAtOnce = false;
    }

    /** Answers the following handshakes with 403. */
    public void reject() {
        rejects = true;
    }

    /** Waits for the next connection that finished its handshake. */
    public Peer accept() throws InterruptedException {
        Peer peer = peers.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        if (peer == null) {
            throw new AssertionError("No connection within " + WAIT_SECONDS + " s");
        }
        return peer;
    }

    @Override
    public void close() throws IOException, InterruptedException {
        server.close();
        acceptor.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
        for (Peer peer : all) {
            peer.drop();
            peer.reader.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
        }
    }

    private static Thread start(Runnable task) {
        Thread thread = new Thread(task, "raw-websocket-server");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private void acceptConnections() {
        while (!server.isClosed()) {
            try {
                Peer peer = new Peer(server.accept());
                all.add(peer);
                peer.reader = start(peer::run);
            } catch (IOException e) {
                // the server is closed, or one connection failed: the test notices that nothing arrives
            }
        }
    }

    /** One connection, seen from the server. */
    public final class Peer {

        private final Socket socket;
        private final DataInputStream in;
        private final OutputStream out;
        private final BlockingQueue<String> texts = new LinkedBlockingQueue<>();
        private final BlockingQueue<Integer> closeCodes = new LinkedBlockingQueue<>();
        private final CountDownLatch gone = new CountDownLatch(1);
        private final CountDownLatch reading = new CountDownLatch(readsAtOnce ? 0 : 1);
        private Thread reader;

        private Peer(Socket socket) throws IOException {
            this.socket = socket;
            this.in = new DataInputStream(socket.getInputStream());
            this.out = socket.getOutputStream();
        }

        /** The next message of the client, or null when none arrives in time. */
        public String pollText(long timeout, TimeUnit unit) throws InterruptedException {
            return texts.poll(timeout, unit);
        }

        /** The code of the next close frame of the client, or null when none arrives in time. */
        public Integer pollCloseCode(long timeout, TimeUnit unit) throws InterruptedException {
            return closeCodes.poll(timeout, unit);
        }

        /** Whether the connection ends in time. All that the client sent has then been read. */
        public boolean awaitDisconnect(long timeout, TimeUnit unit) throws InterruptedException {
            return gone.await(timeout, unit);
        }

        public void startReading() {
            reading.countDown();
        }

        public void sendText(String message) {
            sendText(message, 1);
        }

        /** Sends a message in this number of frames. The cuts can fall inside a character. */
        public void sendText(String message, int frames) {
            write(textFrames(message, frames));
        }

        public void sendClose(int code, String reason) {
            byte[] text = reason.getBytes(StandardCharsets.UTF_8);
            byte[] payload = ByteBuffer.allocate(2 + text.length).putShort((short) code).put(text).array();
            write(frame(FIN | CLOSE, payload));
        }

        /** Ends the connection without a close frame. */
        public void drop() {
            reading.countDown();
            try {
                socket.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private synchronized void write(byte[] bytes) {
            try {
                out.write(bytes);
                out.flush();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private void run() {
            try {
                handshake();
                peers.add(this);
                reading.await();
                readFrames();
            } catch (IOException | UncheckedIOException e) {
                // the connection is over
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                drop();
                gone.countDown();
            }
        }

        private void handshake() throws IOException {
            StringBuilder request = new StringBuilder();
            while (request.indexOf("\r\n\r\n") < 0) {
                request.append((char) in.readUnsignedByte());
            }
            String key = request.toString().lines()
                    .filter(line -> line.regionMatches(true, 0, "Sec-WebSocket-Key:", 0, 18))
                    .map(line -> line.substring(18).trim())
                    .findFirst()
                    .orElseThrow(() -> new IOException("Not a WebSocket handshake"));
            if (rejects) {
                write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                throw new IOException("Rejected");
            }
            ByteArrayOutputStream answer = new ByteArrayOutputStream();
            answer.writeBytes(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                               + "Sec-WebSocket-Accept: " + acceptKey(key) + "\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            String first = greeting;
            if (first != null) {
                answer.writeBytes(textFrames(first, 1));
            }
            write(answer.toByteArray());
        }

        private void readFrames() throws IOException {
            ByteArrayOutputStream message = new ByteArrayOutputStream();
            while (true) {
                int first = in.readUnsignedByte();
                int second = in.readUnsignedByte();
                long length = second & 0x7F;
                if (length == 126) {
                    length = in.readUnsignedShort();
                } else if (length == 127) {
                    length = in.readLong();
                }
                // a client always masks
                byte[] mask = in.readNBytes(4);
                byte[] payload = in.readNBytes(Math.toIntExact(length));
                for (int i = 0; i < payload.length; i++) {
                    payload[i] ^= mask[i % 4];
                }
                int opcode = first & 0x0F;
                if (opcode == CLOSE) {
                    closeCodes.add(payload.length < 2 ? 1005 : ByteBuffer.wrap(payload).getShort() & 0xFFFF);
                    if (answersClose) {
                        write(frame(FIN | CLOSE, payload));
                        return;
                    }
                } else if (opcode == TEXT || opcode == CONTINUATION) {
                    message.writeBytes(payload);
                    if ((first & FIN) != 0) {
                        texts.add(message.toString(StandardCharsets.UTF_8));
                        message.reset();
                    }
                }
            }
        }
    }

    private static String acceptKey(String key) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            return Base64.getEncoder()
                    .encodeToString(sha1.digest((key + ACCEPT_GUID).getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] textFrames(String message, int frames) {
        byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        for (int i = 0; i < frames; i++) {
            byte[] part = Arrays.copyOfRange(bytes, bytes.length * i / frames, bytes.length * (i + 1) / frames);
            int opcode = i == 0 ? TEXT : CONTINUATION;
            result.writeBytes(frame(i == frames - 1 ? FIN | opcode : opcode, part));
        }
        return result.toByteArray();
    }

    private static byte[] frame(int first, byte[] payload) {
        ByteBuffer frame = ByteBuffer.allocate(10 + payload.length);
        frame.put((byte) first);
        if (payload.length < 126) {
            frame.put((byte) payload.length);
        } else if (payload.length <= 0xFFFF) {
            frame.put((byte) 126).putShort((short) payload.length);
        } else {
            frame.put((byte) 127).putLong(payload.length);
        }
        frame.put(payload);
        return Arrays.copyOf(frame.array(), frame.position());
    }
}
