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
package org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.model;

public final class TraitsBuilder {
    private CamelBuilder camel;
    private ContainerBuilder container;
    private EnvironmentBuilder environment;
    private IngressBuilder ingress;
    private KnativeBuilder knative;
    private KnativeServiceBuilder knativeService;
    private MountBuilder mount;
    private OpenapiBuilder openapi;
    private RouteBuilder route;
    private ServiceBuilder service;

    private TraitsBuilder() {
    }

    public static TraitsBuilder traits() {
        return new TraitsBuilder();
    }

    public TraitsBuilder withCamel(CamelBuilder camel) {
        this.camel = camel;
        return this;
    }

    public TraitsBuilder withContainer(ContainerBuilder container) {
        this.container = container;
        return this;
    }

    public TraitsBuilder withEnvironment(EnvironmentBuilder environment) {
        this.environment = environment;
        return this;
    }

    public TraitsBuilder withIngress(IngressBuilder ingress) {
        this.ingress = ingress;
        return this;
    }

    public TraitsBuilder withKnative(KnativeBuilder knative) {
        this.knative = knative;
        return this;
    }

    public TraitsBuilder withKnativeService(KnativeServiceBuilder knativeService) {
        this.knativeService = knativeService;
        return this;
    }

    public TraitsBuilder withMount(MountBuilder mount) {
        this.mount = mount;
        return this;
    }

    public TraitsBuilder withOpenapi(OpenapiBuilder openapi) {
        this.openapi = openapi;
        return this;
    }

    public TraitsBuilder withRoute(RouteBuilder route) {
        this.route = route;
        return this;
    }

    public TraitsBuilder withService(ServiceBuilder service) {
        this.service = service;
        return this;
    }

    public Traits build() {
        Traits traits = new Traits();
        if (camel != null) {
            traits.setCamel(camel.build());
        }
        if (container != null) {
            traits.setContainer(container.build());
        }
        if (environment != null) {
            traits.setEnvironment(environment.build());
        }
        if (ingress != null) {
            traits.setIngress(ingress.build());
        }
        if (knative != null) {
            traits.setKnative(knative.build());
        }
        if (knativeService != null) {
            traits.setKnativeService(knativeService.build());
        }
        if (mount != null) {
            traits.setMount(mount.build());
        }
        if (openapi != null) {
            traits.setOpenapi(openapi.build());
        }
        if (route != null) {
            traits.setRoute(route.build());
        }
        if (service != null) {
            traits.setService(service.build());
        }
        return traits;
    }
}
