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
package org.apache.camel.component.huaweicloud.obs.models;

import java.util.Locale;
import java.util.regex.Pattern;

import org.apache.camel.util.ObjectHelper;

/**
 * Huawei Cloud OBS regions and their endpoints. The endpoint of a region is {@code obs.<region>.myhuaweicloud.com}, so
 * any region ID is accepted, also a region that Huawei Cloud adds later. For a region whose endpoint is on another
 * domain, set the endpoint option instead.
 */
public final class OBSRegion {

    // region IDs are lower-case words of letters and digits joined by hyphens, such as cn-north-4 or eu-west-101
    private static final Pattern REGION_ID = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

    private OBSRegion() {
    }

    /**
     * Determine the endpoint of a region: {@code obs.<region>.myhuaweicloud.com}.
     *
     * @param  regionId                 the region ID, such as cn-north-4
     * @return                          the endpoint of the region
     * @throws IllegalArgumentException if the region ID is empty or is not a region ID
     */
    public static String valueOf(String regionId) {
        return "obs." + normalize(regionId) + ".myhuaweicloud.com";
    }

    /**
     * Check that a region ID is not empty and has the form of a region ID (letters, digits and hyphens). Whether OBS
     * knows the region is left to OBS.
     *
     * @param  regionId                 the region ID, such as cn-north-4
     * @throws IllegalArgumentException if the region ID is empty or is not a region ID
     */
    public static void checkValidRegion(String regionId) {
        normalize(regionId);
    }

    private static String normalize(String regionId) {
        if (ObjectHelper.isEmpty(regionId)) {
            throw new IllegalArgumentException("Unexpected empty parameter: regionId.");
        }
        String id = regionId.toLowerCase(Locale.ROOT);
        if (!REGION_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Unexpected regionId: " + regionId);
        }
        return id;
    }
}
