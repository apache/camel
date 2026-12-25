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
import java.util.Locale;

public class MainModel {

    protected final List<MainGroupModel> groups = new ArrayList<>();
    protected final List<MainOptionModel> options = new ArrayList<>();

    public List<MainGroupModel> getGroups() {
        return groups;
    }

    public void addGroup(MainGroupModel group) {
        groups.add(group);
    }

    public List<MainOptionModel> getOptions() {
        return options;
    }

    public void addOption(MainOptionModel option) {
        options.add(option);
    }

    /**
     * The group of a configuration key: the most specific group whose name the key starts with, ignoring case and
     * dashes, such as camel.security.jasypt (and not camel.security) for camel.security.jasypt.password.
     *
     * @param  key the configuration key, such as camel.security.jasypt.password
     * @return     the group, or null if the key is in no group
     */
    public MainGroupModel findGroup(String key) {
        if (key == null) {
            return null;
        }
        String normKey = normalizeKey(key);
        MainGroupModel answer = null;
        for (MainGroupModel group : groups) {
            if (group.getName() == null) {
                continue;
            }
            String normName = normalizeKey(group.getName());
            if (normKey.startsWith(normName + ".")
                    && (answer == null || normName.length() > normalizeKey(answer.getName()).length())) {
                answer = group;
            }
        }
        return answer;
    }

    /**
     * The options of the group, without the options of a more specific group (such as camel.security.jasypt in
     * camel.security).
     */
    public List<MainOptionModel> getGroupOptions(MainGroupModel group) {
        List<MainOptionModel> answer = new ArrayList<>();
        for (MainOptionModel option : options) {
            if (findGroup(option.getName()) == group) {
                answer.add(option);
            }
        }
        return answer;
    }

    private static String normalizeKey(String key) {
        return key.replace("-", "").toLowerCase(Locale.ENGLISH);
    }

    public static class MainGroupModel {

        private String name;
        private String description;
        private String sourceType;

        public MainGroupModel() {
        }

        public MainGroupModel(String name, String description, String sourceType) {
            this.name = name;
            this.description = description;
            this.sourceType = sourceType;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public String getSourceType() {
            return sourceType;
        }

        public void setSourceType(String sourceType) {
            this.sourceType = sourceType;
        }
    }

    public static class MainOptionModel extends BaseOptionModel {

        private String sourceType;

        public String getSourceType() {
            return sourceType;
        }

        public void setSourceType(String sourceType) {
            this.sourceType = sourceType;
        }
    }
}
