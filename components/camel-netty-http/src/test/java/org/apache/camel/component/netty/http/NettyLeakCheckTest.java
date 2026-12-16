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
package org.apache.camel.component.netty.http;

import io.netty.buffer.ByteBufAllocator;
import io.netty.util.ResourceLeakDetector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The leak check of the test classes must fail on a leaked buffer: when it could not, the leaks went unnoticed for
 * months (CAMEL-22635 detached the log appender that it relied on).
 */
@Isolated("changes the leak detection level of the JVM")
class NettyLeakCheckTest {

    @Test
    void failsOnALeakedBufferEveryTime() {
        ResourceLeakDetector.Level level = ResourceLeakDetector.getLevel();
        // twice: Netty logs a leak only once per JVM, and a test class run again in the same fork must fail again
        for (int i = 0; i < 2; i++) {
            NettyLeakCheck.start();
            ResourceLeakDetector.setLevel(ResourceLeakDetector.Level.PARANOID);
            leakBuffer();

            AssertionError error = assertThrows(AssertionError.class, NettyLeakCheck::verify, "run " + i);
            assertTrue(error.getMessage().contains("leakBuffer"),
                    "the report should show where the buffer was created: " + error.getMessage());
            assertEquals(level, ResourceLeakDetector.getLevel(), "the check should restore the level");
        }
    }

    @Test
    void passesWhenTheBufferIsReleased() {
        ResourceLeakDetector.Level level = ResourceLeakDetector.getLevel();
        NettyLeakCheck.start();
        ResourceLeakDetector.setLevel(ResourceLeakDetector.Level.PARANOID);
        ByteBufAllocator.DEFAULT.buffer(16).writeInt(1).release();

        assertDoesNotThrow(NettyLeakCheck::verify);
        assertEquals(level, ResourceLeakDetector.getLevel(), "the check should restore the level");
    }

    private static void leakBuffer() {
        // the buffer is not released, and not referenced once the method returns
        ByteBufAllocator.DEFAULT.buffer(16).writeInt(1);
    }
}
