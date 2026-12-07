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
package org.apache.camel.component.netty.http.handlers;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.util.concurrent.atomic.AtomicReference;

import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultHttpRequest;
import io.netty.handler.codec.http.DefaultHttpResponse;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.apache.camel.component.netty.http.OutboundStreamHttpRequest;
import org.apache.camel.component.netty.http.OutboundStreamHttpResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpOutboundStreamHandlerTest {

    private final EmbeddedChannel channel = new EmbeddedChannel(new HttpOutboundStreamHandler());

    @AfterEach
    void close() {
        channel.finishAndReleaseAll();
    }

    @ParameterizedTest
    @CsvSource({ "false,false", "true,false", "true,true" })
    void responseReportsHeaderFailure(boolean delayHeaderFailure, boolean failBody) throws IOException {
        IOException failure = new IOException("Cannot write headers");
        AtomicReference<ChannelPromise> headers = new AtomicReference<>();
        channel.pipeline().addFirst(new ChannelOutboundHandlerAdapter() {
            @Override
            public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                if (msg instanceof HttpResponse) {
                    if (delayHeaderFailure) {
                        headers.set(promise);
                    } else {
                        promise.setFailure(failure);
                    }
                } else {
                    ctx.write(msg, promise);
                }
            }
        });

        InputStream body = InputStream.nullInputStream();
        if (failBody) {
            body.close();
        }
        ChannelFuture response = channel.writeAndFlush(new OutboundStreamHttpResponse(
                body,
                new DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK)));
        if (delayHeaderFailure) {
            assertFalse(response.isDone(), "The body completed while the headers were still pending");
            headers.get().setFailure(failure);
        }

        assertSame(failure, response.cause());
        assertFalse(channel.isActive());
        assertThrows(IOException.class, body::read, "The response stream must be closed");
    }

    @Test
    void cancellingQueuedResponseClosesBodyWithoutWritingIt() {
        InputStream body = InputStream.nullInputStream();
        ChannelFuture response = channel.write(new OutboundStreamHttpResponse(
                body, new DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK)));
        assertTrue(response.cancel(false));
        channel.flush();

        assertInstanceOf(HttpResponse.class, channel.readOutbound());
        assertNull(channel.readOutbound());
        assertThrows(IOException.class, body::read);
    }

    @Test
    void requestReportsHeaderSuccessAndClosesOnBodyFailure() throws Exception {
        InputStream body = InputStream.nullInputStream();
        body.close();
        // A successful first chunk flushes the headers before the source fails.
        InputStream partial = new SequenceInputStream(new ByteArrayInputStream(new byte[16384]), body);
        ChannelFuture request = channel.writeAndFlush(new OutboundStreamHttpRequest(
                partial,
                new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST, "/")));

        assertTrue(request.isSuccess(), "The client write promise covers the request headers");
        assertFalse(channel.isActive(), "The incomplete request must close the connection");
    }
}
