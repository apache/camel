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
 * With {@code idempotent=true}, which {@code noop=true} turns on, the consumer skips a file whose key is in its
 * idempotent repository. It stores the key when a poll picks the file ({@code idempotentEager}, true by default except
 * with an idempotent read lock) or when the exchange completes, and removes it when the exchange fails. The key is the
 * directory and the name, {@code in/f1}, as Camel keys the file by its absolute path ({@code GenericFileConsumer}), so
 * an idempotent consumer EIP keyed by {@code ${header.CamelFileName}}, the relative name, does not match it when both
 * use the same repository.
 * <p>
 * A poll is taken to pick one file. With {@code idempotentEager=true} the consumer stores the names of all the files a
 * poll lists before it routes the first, so a crash also leaves the names of the files of the poll not yet started; the
 * model keeps only the name of the file in flight.
 * <p>
 * Its conformance tests are {@code FileConformanceTest} and {@code FileCrashConformanceTest} in the camel-file tests.
 */
public final class FileConsumerModel extends ConsumerModel {

    private final String directory;
    private final Options options;
    private final Repository idempotentRepository;

    public FileConsumerModel(String directory) {
        this(directory, Options.NONE, null);
    }

    private FileConsumerModel(String directory, Options options, Repository idempotentRepository) {
        this.directory = directory;
        this.options = options;
        this.idempotentRepository = idempotentRepository;
    }

    /**
     * This consumer, with an option of the endpoint, such as {@code noop=true}.
     */
    public FileConsumerModel option(String name, String value) {
        return new FileConsumerModel(directory, options.with(name, value), idempotentRepository);
    }

    /**
     * This consumer, with the {@code idempotentRepository} option set to the given repository.
     */
    public FileConsumerModel idempotentRepository(Repository repository) {
        return new FileConsumerModel(directory, options.with("idempotentRepository", "#" + repository.name()), repository);
    }

    /**
     * The repository of the {@code idempotentRepository} option when the consumer is idempotent, else null.
     */
    Repository idempotentRepository() {
        return idempotent() ? idempotentRepository : null;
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
    boolean readsBounds() {
        return true;
    }

    @Override
    String noun() {
        return "file";
    }

    @Override
    List<String> limitations() {
        List<String> rules = new ArrayList<>(
                options.unreadFlags(List.of(
                        "noop", "delete", "idempotent", "idempotentEager", "readLockMarkerFile",
                        "readLockDeleteOrphanLockFiles")));
        if (options.isSet("preMove")) {
            rules.add("preMove: the file is moved before the route runs, so where a crash leaves it depends on the"
                      + " target; this is not in the file model");
        }
        if (noop() && idempotent() && !delete() && idempotentRepository == null) {
            rules.add("noop=true without an idempotentRepository: the files read are kept in a memory repository of"
                      + " 1000 entries, a limit the model does not have; past 1000 files a file that stays in the"
                      + " inbox is read again");
        }
        if (noop() && !idempotent() && !delete()) {
            rules.add("noop=true with idempotent=false: the file stays in the inbox and is read again on every poll");
        }
        boolean markerFile = options.bool("readLockMarkerFile", true);
        boolean deleteOrphans = options.bool("readLockDeleteOrphanLockFiles", true);
        boolean usesMarker = "markerFile".equals(readLock())
                || ("changed".equals(readLock()) || "fileLock".equals(readLock())) && markerFile;
        if (usesMarker && !deleteOrphans) {
            rules.add("readLock=" + readLock() + " with readLockDeleteOrphanLockFiles=false: a crash leaves the"
                      + " .camelLock file, and after the restart the file it marks is not picked up");
        }
        if ("rename".equals(readLock()) && markerFile) {
            rules.add("readLock=rename with readLockMarkerFile=true: the .camelLock file is not deleted when the"
                      + " consumer starts (CAMEL-27913), so after a crash the file is not picked up");
        }
        if (idempotent() && options.isSet("idempotentKey")) {
            rules.add("idempotentKey: the file model keys the idempotent repository by the path of the file, not by"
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
     * The key of a file in the idempotent repository: its directory and its name, as Camel keys it by its absolute
     * path.
     */
    private String key(String name) {
        return directory + "/" + name;
    }

    /**
     * In: the files a poll can pick now, by name. A file whose exchange is still in flight, or whose completion a seda
     * producer handed over to a request in its queue, is in the in-progress repository of the consumer, which is in
     * memory, so a poll skips it until the completion removes it ({@code GenericFileOnCompletion}) or a crash empties
     * it.
     */
    @Override
    List<String> readable(State s, Program program) {
        return s.inbox().stream()
                .filter(name -> !idempotent()
                        || !s.keys().getOrDefault(repository().name(), Map.of()).containsKey(key(name)))
                .filter(name -> !inProgress(s, name))
                .toList();
    }

    private static boolean inProgress(State s, String name) {
        return s.exchanges().stream().flatMap(x -> x.completions().stream()).anyMatch(c -> isInput(c, name))
                || s.queues().values().stream().flatMap(List::stream).flatMap(r -> r.completions().stream())
                        .anyMatch(c -> isInput(c, name));
    }

    private static boolean isInput(Completion c, String name) {
        return c.owner() == Completion.INPUT && c.key().equals(name);
    }

    /**
     * In: a poll picks the file, and the route starts with an exchange for it.
     */
    @Override
    void read(Search.Successors next, int route, String name) {
        Change change = next.branch();
        change.event(new Event.Read(next.message(name)));
        change.start(route, name, new Completion(route, Completion.INPUT, name, false));
        if (eagerKey()) {
            change.store(repository(), key(name), name);
            change.event(new Event.NameStored(next.message(name), repository().name()));
        }
    }

    @Override
    boolean acts(Completion completion, boolean failed) {
        return true;
    }

    @Override
    void complete(Change change, Exchange x, Completion completion) {
        // the key of the completion is the name of the file, also when the exchange that completes is a copy that a
        // seda producer handed the completion over to
        VerifyMessage m = change.message(completion.key());
        if (x.failed()) {
            if (idempotent()) {
                change.remove(repository(), key(m.name()));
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
            change.store(repository(), key(m.name()), m.name());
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
