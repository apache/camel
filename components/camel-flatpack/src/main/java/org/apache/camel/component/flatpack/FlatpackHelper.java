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
package org.apache.camel.component.flatpack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.sf.flatpack.DataError;
import net.sf.flatpack.DataSet;

/**
 * Helper for the parse errors of a FlatPack {@link DataSet}.
 */
public final class FlatpackHelper {

    private FlatpackHelper() {
    }

    /**
     * The errors that fail a parse: every error, except the warnings of the lines that allowShortLines padded and
     * ignoreExtraColumns truncated, which are rows of the DataSet. A warning of a line that FlatPack left out, such as
     * a delimited line with an odd number of text qualifiers, fails.
     * <p/>
     * The cursor of the DataSet is moved to the top.
     */
    public static List<DataError> failingErrors(DataSet dataSet) {
        List<DataError> errors = dataSet.getErrors();
        if (errors == null || errors.isEmpty()) {
            return List.of();
        }
        Set<Integer> rowNumbers = new HashSet<>();
        dataSet.goTop();
        while (dataSet.next()) {
            rowNumbers.add(dataSet.getRowNo());
        }
        dataSet.goTop();

        List<DataError> answer = new ArrayList<>();
        for (DataError error : errors) {
            if (error.getErrorLevel() > 1 || !rowNumbers.contains(error.getLineNo())) {
                answer.add(error);
            }
        }
        return answer;
    }
}
