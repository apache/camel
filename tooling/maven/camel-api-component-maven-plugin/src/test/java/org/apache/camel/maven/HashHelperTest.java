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
package org.apache.camel.maven;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The generator cache must change whenever something that shapes the generated sources changes, otherwise the sources
 * are not regenerated and go stale.
 */
public class HashHelperTest {

    @Test
    public void testRequiredOptionsOfAnApiAreHashed() {
        ApiProxy api = new ApiProxy();
        api.setApiName("history");
        String before = new HashHelper().hash("apis", new ApiProxy[] { api }).toString();

        api.setRequiredOptions(new String[] { "startHistoryId" });
        String after = new HashHelper().hash("apis", new ApiProxy[] { api }).toString();

        assertNotEquals(before, after);
    }

    @Test
    public void testNullableOptionsOfAnApiAreHashed() {
        ApiProxy api = new ApiProxy();
        api.setApiName("history");
        String before = new HashHelper().hash("apis", new ApiProxy[] { api }).toString();

        api.setNullableOptions(new String[] { "labelId" });
        String after = new HashHelper().hash("apis", new ApiProxy[] { api }).toString();

        assertNotEquals(before, after);
    }

    @Test
    public void testFingerprintFollowsTheContentOfTheJar(@TempDir Path dir) throws Exception {
        Path jar = dir.resolve("plugin.jar");
        Files.writeString(jar, "version 1");
        String first = ApiComponentGeneratorMojo.fingerprint(jar);
        assertNotNull(first);
        // same content, same fingerprint, so an unchanged plugin does not regenerate the sources
        assertEquals(first, ApiComponentGeneratorMojo.fingerprint(jar));

        // a rebuilt plugin with other content regenerates them, although a SNAPSHOT keeps its version
        Files.writeString(jar, "version 2");
        assertNotEquals(first, ApiComponentGeneratorMojo.fingerprint(jar));
    }

    @Test
    public void testNoFingerprintForAClassesDirectory(@TempDir Path dir) throws Exception {
        assertNull(ApiComponentGeneratorMojo.fingerprint(dir));
    }
}
