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
import net.sf.flatpack.Parser;
import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultProducer;

class FlatpackProducer extends DefaultProducer {
    private FlatpackEndpoint endpoint;

    FlatpackProducer(FlatpackEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        Parser parser = endpoint.createParser(exchange);
        DataSet dataSet = parser.parse();

        List<DataError> errors = failingErrors(dataSet);
        if (!errors.isEmpty()) {
            throw new FlatpackException(
                    String.format("Flatpack has found %s errors while parsing", errors.size()), exchange, errors);
        }

        if (endpoint.isSplitRows()) {
            int counter = 0;
            // stop at the first row that fails in the consumer route
            while (exchange.getException() == null && dataSet.next()) {
                // each row gets its own DataSet, as the next row moves the cursor of the parsed DataSet
                endpoint.processDataSet(exchange, new DataSetRow(dataSet), counter++);
            }
        } else {
            endpoint.processDataSet(exchange, dataSet, dataSet.getRowCount());
        }
    }

    /**
     * The errors that fail the producer: every error, except the warnings of the lines that allowShortLines padded and
     * ignoreExtraColumns truncated, which are rows of the DataSet. A warning of a line that FlatPack left out, such as
     * a delimited line with an odd number of text qualifiers, fails.
     */
    private static List<DataError> failingErrors(DataSet dataSet) {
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
