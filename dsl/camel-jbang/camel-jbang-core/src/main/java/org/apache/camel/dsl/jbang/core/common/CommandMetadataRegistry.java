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
package org.apache.camel.dsl.jbang.core.common;

import java.util.Set;

import org.aesh.command.metadata.CommandMetadataProvider;
import org.aesh.command.metadata.MetadataRegistry;

/**
 * The aesh metadata of the commands of the CLI, which the aesh annotation processor generates at compile time: aesh
 * then does not read the annotations of a command at run time, which creates a proxy class for each kind of annotation.
 * <p>
 * The processor also generates a registry of that metadata, with a fixed name (the {@code aeshRegistryClass} option in
 * the pom of camel-jbang-core), which this registry asks: a command that is not in it (such as the command of a plugin)
 * costs no search of the class path.
 * <p>
 * aesh looks up the metadata of a command class, and then of its super classes, so a command without metadata of its
 * own gets the metadata of the command it extends, which misses its own options. A command that a plugin extends with
 * options of its own (Export, by KubernetesExport) is therefore excluded: aesh reads the annotations of both at run
 * time. CommandTree fails when a command would get the metadata of its super class while it has options of its own.
 * <p>
 * Not a record: the equals of a record (which aesh calls when the registry is set) starts the method handles of the JDK
 * (about 200 classes), which costs more than the metadata saves on a short command.
 */
// not a record (see above): do not convert it to one
public final class CommandMetadataRegistry implements MetadataRegistry {

    private final MetadataRegistry generated;
    private final Set<String> excluded;

    /**
     * @param generated the registry that the aesh annotation processor generates
     * @param excluded  the classes to read the annotations of at run time (and their super classes without metadata)
     */
    public CommandMetadataRegistry(MetadataRegistry generated, Set<String> excluded) {
        this.generated = generated;
        this.excluded = excluded;
    }

    public Set<String> excluded() {
        return excluded;
    }

    @Override
    public CommandMetadataProvider<?> get(String commandClassName) {
        return excluded.contains(commandClassName) ? null : generated.get(commandClassName);
    }
}
