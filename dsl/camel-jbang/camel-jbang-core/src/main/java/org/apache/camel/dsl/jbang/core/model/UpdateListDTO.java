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
package org.apache.camel.dsl.jbang.core.model;

import java.util.Map;

import org.apache.camel.util.json.JsonObject;

public class UpdateListDTO {

    private String version;
    private String runtime;
    private String runtimeVersion;
    private String description;
    private String recipesVersion;

    public UpdateListDTO() {
    }

    public UpdateListDTO(String version, String runtime, String runtimeVersion, String description) {
        this(version, runtime, runtimeVersion, description, null);
    }

    /**
     * @param recipesVersion the release of the Camel upgrade recipes that updates to the version, such as 4.24.0 for
     *                       the LTS release 4.18.6, or null
     */
    public UpdateListDTO(String version, String runtime, String runtimeVersion, String description,
                         String recipesVersion) {
        this.version = version;
        this.runtime = runtime;
        this.runtimeVersion = runtimeVersion;
        this.description = description;
        this.recipesVersion = recipesVersion;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public String getRuntime() {
        return runtime;
    }

    public void setRuntime(String runtime) {
        this.runtime = runtime;
    }

    public String getRuntimeVersion() {
        return runtimeVersion;
    }

    public void setRuntimeVersion(String runtimeVersion) {
        this.runtimeVersion = runtimeVersion;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getRecipesVersion() {
        return recipesVersion;
    }

    public void setRecipesVersion(String recipesVersion) {
        this.recipesVersion = recipesVersion;
    }

    public Map<String, Object> toMap() {
        JsonObject jo = new JsonObject();
        jo.put("camelVersion", version);
        jo.put("runtime", runtime);
        if (runtimeVersion != null) {
            jo.put("runtimeVersion", runtimeVersion);
        }
        if (description != null) {
            jo.put("description", description);
        }
        if (recipesVersion != null) {
            jo.put("recipesVersion", recipesVersion);
        }
        return jo;
    }
}
