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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.util.List;
import java.util.stream.Collectors;

import org.apache.camel.dsl.jbang.core.commands.action.MessageReplay.Result;
import org.apache.camel.dsl.jbang.core.commands.action.ReplyComparison;

/**
 * The question the AI panel is opened with to explain why a replayed message is not as it was recorded (Shift+F8 on the
 * Replay tab): each value that is different, the calls that are new or gone, where the route is in the source, and how
 * to replay again. A difference can be meant, a mistake, or a value that is different each time, so the AI is asked to
 * tell which, and not to change the files on its own. It is put in the input of the panel, for the user to send with
 * Enter or change first.
 */
final class ReplayAiPrompt {

    /** The most differences that are listed, so a big message does not flood the question. */
    static final int MAX_DIFFERENCES = 10;
    /** The most characters of a value that are quoted. */
    static final int MAX_VALUE = 300;

    private ReplayAiPrompt() {
    }

    /** Whether a message has something to explain. */
    static boolean isDifferent(Result result) {
        return Result.DIFFERENT.equals(result.status());
    }

    /**
     * @param info   the integration the messages were replayed to, or null when it does not run
     * @param run    the replay
     * @param result the message to ask about
     * @param folder the folder of the recording, as the tools take it
     */
    static String of(IntegrationInfo info, MessageReplays.Run run, Result result, String folder) {
        MessageReplays.Request request = run.request();
        StringBuilder sb = new StringBuilder();
        sb.append("Explain why route ").append(request.route()).append(" of the integration ").append(request.name())
                .append(" does not do the same as when its messages were recorded. I replayed the recording ")
                .append(folder).append(": ").append(MessageReplays.summary(run)).append(".\n");
        String source = source(info, request.route());
        if (source != null) {
            sb.append("The route is at ").append(source).append(".\n");
        }
        sb.append("Message ").append(result.message());
        if (result.request() != null) {
            sb.append(" (").append(result.request()).append(')');
        }
        sb.append(" is different:\n");
        if (result.reason() != null) {
            sb.append("- ").append(result.reason()).append('\n');
        }
        List<ReplyComparison.Difference> differences = result.differences();
        differences.stream().limit(MAX_DIFFERENCES).forEach(d -> difference(sb, d));
        if (differences.size() > MAX_DIFFERENCES) {
            sb.append("- and ").append(differences.size() - MAX_DIFFERENCES).append(" more values\n");
        }
        result.changes().forEach(c -> sb.append("- it ").append(ReplayTab.text(c)).append('\n'));
        if (!result.notRestored().isEmpty()) {
            sb.append("The replay could not give the route these as they were recorded: ")
                    .append(String.join(", ", result.notRestored())).append(".\n");
        }
        String others = run.results().stream().filter(r -> r != result && isDifferent(r)).map(Result::message)
                .limit(MAX_DIFFERENCES).collect(Collectors.joining(", "));
        if (!others.isEmpty()) {
            sb.append("These messages are different too: ").append(others).append(".\n");
        }
        sb.append("Read the route, and tell for each difference which step makes it, and whether it looks like a change")
                .append(" that is meant, a mistake in the route, or a value that is different each time, such as a time")
                .append(" or a generated id, which I can ignore. Suggest what to change, if anything, but make no")
                .append(" changes to the files unless I agree. After a change, ").append(TuiReplayTools.REPLAY)
                .append(" with routeId ").append(request.route()).append(" and folder ").append(folder);
        if (!request.ignore().isEmpty()) {
            sb.append(" and ignore ").append(String.join(",", request.ignore()));
        }
        sb.append(" tells whether it is the same again.");
        return sb.toString();
    }

    private static void difference(StringBuilder sb, ReplyComparison.Difference d) {
        sb.append("- ").append(d.call() != null ? "sent to " + ReplayTab.name(d.call()) : "the answer").append(", ")
                .append(d.where()).append(": recorded ").append(value(d.recorded())).append(", now ")
                .append(value(d.now())).append('\n');
    }

    private static String value(String value) {
        return value == null ? "nothing" : '`' + TuiHelper.truncate(ReplayTab.oneLine(value), MAX_VALUE) + '`';
    }

    private static String source(IntegrationInfo info, String route) {
        return info == null
                ? null
                : info.routes.stream().filter(r -> route.equals(r.routeId) && r.source != null).map(r -> r.source)
                        .findFirst().orElse(null);
    }
}
