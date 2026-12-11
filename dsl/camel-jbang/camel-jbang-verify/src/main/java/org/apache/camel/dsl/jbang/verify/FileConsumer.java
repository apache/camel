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
package org.apache.camel.dsl.jbang.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.dsl.jbang.verify.State.Completion;
import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * The file model, consumer. One poll thread reads one file at a time from the inbox. When the exchange completes, the
 * file is moved to {@code move} ({@code .camel} by default), deleted with {@code delete=true}, or left in place with
 * {@code noop=true}. When it fails, the file is left in the inbox to be read again, or moved to {@code moveFailed}.
 * What is on disk survives a crash, so after a restart the files still in the inbox are read again.
 * <p>
 * With {@code delete=true} and {@code noop=true}, delete wins, as in {@code FileProcessStrategyFactory}.
 * <p>
 * With {@code idempotent=true}, which {@code noop=true} turns on, the consumer skips a file whose name is in its
 * idempotent repository. It stores the name when a poll picks the file ({@code idempotentEager}, true by default except
 * with an idempotent read lock) or when the exchange completes, and removes it when the exchange fails.
 * <p>
 * A poll is taken to pick one file. With {@code idempotentEager=true} the consumer stores the names of all the files a
 * poll lists before it routes the first, so a crash also leaves the names of the files of the poll not yet started; the
 * model keeps only the name of the file in flight.
 */
public final class FileConsumer extends Model {

    private final String directory;
    private final Options options;
    private final Repository idempotentRepository;

    public FileConsumer(String directory) {
        this(directory, Options.NONE, null);
    }

    private FileConsumer(String directory, Options options, Repository idempotentRepository) {
        this.directory = directory;
        this.options = options;
        this.idempotentRepository = idempotentRepository;
    }

    /**
     * This consumer, with an option of the endpoint, such as {@code noop=true}.
     */
    public FileConsumer option(String name, String value) {
        return new FileConsumer(directory, options.with(name, value), idempotentRepository);
    }

    /**
     * This consumer, with the {@code idempotentRepository} option set to the given repository.
     */
    public FileConsumer idempotentRepository(Repository repository) {
        return new FileConsumer(directory, options.with("idempotentRepository", "#" + repository.name()), repository);
    }

    private boolean noop() {
        return options.bool("noop", false);
    }

    private boolean delete() {
        return options.bool("delete", false);
    }

    private boolean idempotent() {
        return options.bool("idempotent", noop());
    }

    private String readLock() {
        return options.get("readLock", "none");
    }

    private boolean idempotentEager() {
        return options.bool("idempotentEager", !readLock().startsWith("idempotent"));
    }

    private boolean eagerKey() {
        return idempotent() && idempotentEager();
    }

    /**
     * The repository of the names of the files read: the one given, else the {@code MemoryIdempotentRepository} that
     * the consumer creates.
     */
    private Repository repository() {
        if (idempotentRepository != null) {
            return idempotentRepository;
        }
        return Repository.memory("the memory repository of file:" + directory)
                .assumed("MemoryIdempotentRepository, which keeps the last 1000 names");
    }

    @Override
    public String text() {
        return "file:" + directory + options.query();
    }

    @Override
    String name() {
        return "file";
    }

    @Override
    List<String> limitations() {
        List<String> rules = new ArrayList<>();
        if (options.isSet("preMove")) {
            rules.add("preMove: the file is moved before the route runs, so where a crash leaves it depends on the"
                      + " target; this is not in the file model");
        }
        if (noop() && !delete() && !options.isSet("idempotent") && idempotentRepository == null) {
            rules.add("noop=true without an idempotentRepository: the names of the files read are kept in memory"
                      + " (1000 entries), so after a restart every file is read again");
        }
        if (noop() && !idempotent() && !delete()) {
            rules.add("noop=true with idempotent=false: the file stays in the inbox and is read again on every poll");
        }
        boolean markerFile = options.bool("readLockMarkerFile", true);
        boolean deleteOrphans = options.bool("readLockDeleteOrphanLockFiles", true);
        if (("markerFile".equals(readLock()) || "changed".equals(readLock()) && markerFile) && !deleteOrphans) {
            rules.add("readLock=" + readLock() + " with readLockDeleteOrphanLockFiles=false: a crash leaves the"
                      + " .camelLock file, and after the restart the file it marks is not picked up");
        }
        Map<String, String> orphans = Map.of("rename", "CAMEL-27913", "fileLock", "CAMEL-28274");
        if (orphans.containsKey(readLock()) && markerFile) {
            rules.add("readLock=" + readLock() + " with readLockMarkerFile=true: the .camelLock file is not deleted"
                      + " when the consumer starts (" + orphans.get(readLock()) + "), so after a crash the file is"
                      + " not picked up");
        }
        if (idempotent() && options.isSet("idempotentKey")) {
            rules.add("idempotentKey: the file model keys the idempotent repository by the name of the file, not by"
                      + " another expression");
        }
        if (readLock().startsWith("idempotent")) {
            rules.add("readLock=" + readLock() + ": the read locks that use an idempotent repository are not in the"
                      + " file model");
        }
        return rules;
    }

    @Override
    List<String> assumptions() {
        if (idempotent() && repository().assumption() != null) {
            return List.of(repository().describe());
        }
        return List.of();
    }

    /**
     * In: the files a poll can pick now, by name.
     */
    List<String> readable(State s) {
        return s.inbox().stream()
                .filter(name -> !idempotent() || !s.keys().getOrDefault(repository().name(), Map.of()).containsKey(name))
                .toList();
    }

    /**
     * In: a poll picks the file, and the route starts with an exchange for it.
     */
    void read(Search.Successors next, String name) {
        Change change = next.branch();
        change.event(new Event.Read(next.message(name)));
        change.start(name);
        if (eagerKey()) {
            change.store(repository(), name, name);
            change.event(new Event.NameStored(next.message(name), repository().name()));
        }
    }

    @Override
    boolean acts(Completion completion, boolean failed) {
        return true;
    }

    @Override
    void complete(Change change, Exchange x, Completion completion) {
        Message m = change.message(x);
        if (x.failed()) {
            if (idempotent()) {
                change.remove(repository(), m.name());
                change.event(new Event.NameRemoved(m, repository().name()));
            }
            String moveFailed = options.get("moveFailed", null);
            if (moveFailed != null) {
                change.removeFile(m.name());
                change.event(new Event.Moved(m, moveFailed));
            } else {
                change.event(new Event.Stays(m, ""));
            }
            return;
        }
        if (idempotent() && !idempotentEager()) {
            change.store(repository(), m.name(), m.name());
            change.event(new Event.NameStored(m, repository().name()));
        }
        if (delete()) {
            change.removeFile(m.name());
            change.event(new Event.Moved(m, null));
        } else if (noop()) {
            change.event(new Event.Stays(m, " (noop=true)"));
        } else {
            change.removeFile(m.name());
            change.event(new Event.Moved(m, options.get("move", ".camel")));
        }
    }

    @Override
    void crash(Change change) {
        if (idempotent() && !repository().persistent()) {
            change.clear(repository());
        }
    }
}
