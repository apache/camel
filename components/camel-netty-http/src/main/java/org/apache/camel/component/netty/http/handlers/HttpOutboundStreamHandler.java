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

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.handler.stream.ChunkedWriteHandler;
import org.apache.camel.component.netty.http.OutboundStreamHttpRequest;
import org.apache.camel.component.netty.http.OutboundStreamHttpResponse;

public class HttpOutboundStreamHandler extends ChunkedWriteHandler {
    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (msg instanceof OutboundStreamHttpRequest outboundStreamHttpRequest) {
            super.write(ctx, outboundStreamHttpRequest.getRequest(), promise);
            // the headers are sent before the body, so a body that fails to be read or written leaves the message
            // incomplete: close the connection, otherwise the peer waits for the rest of the body
            promise = ctx.newPromise().addListener(ChannelFutureListener.CLOSE_ON_FAILURE);
        } else if (msg instanceof OutboundStreamHttpResponse outboundStreamHttpResponse) {
            // Connection: close must wait for the last chunk, and a failed header write must reach the caller.
            ChannelPromise headers = ctx.newPromise();
            ChannelPromise body = ctx.newPromise();
            ChannelPromise caller = promise.unvoid();
            headers.addListener(header -> body.addListener(content -> {
                Throwable cause = header.isSuccess() ? content.cause() : header.cause();
                if (cause == null) {
                    caller.trySuccess();
                } else {
                    caller.tryFailure(cause);
                }
            }));
            // The headers may already be queued when the caller cancels. Discard the unwritten body.
            caller.addListener(f -> {
                if (f.isCancelled()) {
                    body.cancel(false);
                }
            });
            super.write(ctx, outboundStreamHttpResponse.getResponse(),
                    headers.addListener(ChannelFutureListener.CLOSE_ON_FAILURE));
            promise = body;
        }

        super.write(ctx, msg, promise);
    }
}
