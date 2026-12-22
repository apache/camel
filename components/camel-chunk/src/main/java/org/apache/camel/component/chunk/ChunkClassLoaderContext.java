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
package org.apache.camel.component.chunk;

import java.io.InputStream;

import org.apache.camel.util.FileUtil;

/**
 * The jar context that Camel gives a Chunk theme (Theme.setJarContext(Object)), to load the template files with a class
 * loader.
 * <p/>
 * Chunk calls the method getResourceAsStream(String) of this object by reflection, with a resource path that starts
 * with a slash, such as /themes/hello.chtml. A {@link ClassLoader} does not find a resource name with a leading slash,
 * so this context removes it before it asks the class loader.
 * <p/>
 * This class is internal to the Chunk component. It is public only because Chunk calls it by reflection.
 */
public final class ChunkClassLoaderContext {

    private final ClassLoader classLoader;

    public ChunkClassLoaderContext(ClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    public InputStream getResourceAsStream(String name) {
        if (name == null) {
            return null;
        }
        return classLoader.getResourceAsStream(FileUtil.stripLeadingSeparator(name));
    }

    @Override
    public String toString() {
        return "ChunkClassLoaderContext[" + classLoader + "]";
    }
}
