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
package org.apache.camel.test.infra.wolfdefender.services;

import org.apache.camel.spi.annotations.InfraService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Downloads the pinned Wolf-Defender model files into a local cache once, checks them, and reports the directory. A
 * directory set with {@code wolfDefender.modelDirectory} is only checked, never changed. The cache root is
 * {@code ~/.camel-test/wolf-defender}, or {@code wolfDefender.cacheDirectory}.
 */
@InfraService(service = WolfDefenderInfraService.class,
              description = "Wolf-Defender Small prompt-injection model files, downloaded once and checked",
              serviceAlias = { "wolf-defender" },
              serviceVersion = WolfDefenderService.REVISION)
public class WolfDefenderLocalInfraService implements WolfDefenderInfraService {

    private static final Logger LOG = LoggerFactory.getLogger(WolfDefenderLocalInfraService.class);

    private final WolfDefenderService model;

    public WolfDefenderLocalInfraService() {
        this(new WolfDefenderService(
                WolfDefenderService.configuredDirectory(), WolfDefenderService.existingDirectory() == null));
    }

    WolfDefenderLocalInfraService(WolfDefenderService model) {
        this.model = model;
    }

    @Override
    public void initialize() {
        model.initialize();
        registerProperties();
        LOG.info("Wolf-Defender model files ready in {}", modelDirectory());
    }

    @Override
    public void registerProperties() {
        System.setProperty(WolfDefenderService.MODEL_DIRECTORY, modelDirectory());
    }

    @Override
    public void shutdown() {
        // the model files stay in the cache for the next run
    }

    @Override
    public String modelDirectory() {
        return model.getModelDirectory().toString();
    }

    @Override
    public String revision() {
        return WolfDefenderService.REVISION;
    }
}
