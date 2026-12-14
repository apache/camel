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
package org.apache.camel.tooling.model;

import java.util.ArrayList;
import java.util.List;

public class PojoBeanModel extends ArtifactModel<PojoBeanModel.PojoBeanOptionModel> {

    private String interfaceType;

    /** The interface the bean implements (org.apache.camel.AggregationStrategy), when it is a known Camel interface. */
    public String getInterfaceType() {
        return interfaceType;
    }

    public void setInterfaceType(String interfaceType) {
        this.interfaceType = interfaceType;
    }

    protected final List<PojoBeanModel.PojoBeanOptionModel> options = new ArrayList<>();

    public PojoBeanModel() {
    }

    @Override
    public void addOption(PojoBeanModel.PojoBeanOptionModel option) {
        options.add(option);
    }

    @Override
    public List<PojoBeanOptionModel> getOptions() {
        return options;
    }

    @Override
    public Kind getKind() {
        return Kind.bean;
    }

    public static class PojoBeanOptionModel extends BaseOptionModel {

    }
}
