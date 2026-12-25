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
package org.apache.camel.component.spring.batch;

import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.SimpleRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.JobOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The producer starts the job with the JobOperator only when one is set on the endpoint or the component; otherwise it
 * runs the job with the (deprecated) JobLauncher as before, also when the registry has a JobOperator bean.
 */
public class SpringBatchJobOperatorTest {

    private final Job job = mock(Job.class);
    private final JobExecution jobExecution = mock(JobExecution.class);
    private final SimpleRegistry registry = new SimpleRegistry();
    private CamelContext camelContext;

    @BeforeEach
    public void setUp() {
        registry.bind("mockJob", job);
        camelContext = new DefaultCamelContext(registry);
    }

    @AfterEach
    public void tearDown() {
        camelContext.stop();
    }

    @Test
    public void shouldStartJobWithJobOperatorOfEndpoint() throws Exception {
        JobOperator jobOperator = jobOperator();
        JobOperator otherJobOperator = jobOperator();
        registry.bind("jobOperator", jobOperator);
        registry.bind("otherJobOperator", otherJobOperator);

        Object body = sendTo("spring-batch:mockJob?jobOperator=#otherJobOperator");

        assertSame(jobExecution, body);
        verify(otherJobOperator).start(eq(job), any(JobParameters.class));
        verify(jobOperator, never()).start(any(Job.class), any(JobParameters.class));
        verify(otherJobOperator, never()).run(any(Job.class), any(JobParameters.class));
        SpringBatchEndpoint endpoint = camelContext.getEndpoint("spring-batch:mockJob?jobOperator=#otherJobOperator",
                SpringBatchEndpoint.class);
        assertSame(otherJobOperator, endpoint.getJobOperator());
    }

    @Test
    public void shouldStartJobWithJobOperatorOfComponent() throws Exception {
        JobOperator jobOperator = jobOperator();
        SpringBatchComponent component = new SpringBatchComponent();
        component.setJobOperator(jobOperator);
        camelContext.addComponent("spring-batch", component);

        Object body = sendTo("spring-batch:mockJob");

        assertSame(jobExecution, body);
        verify(jobOperator).start(eq(job), any(JobParameters.class));
        verify(jobOperator, never()).run(any(Job.class), any(JobParameters.class));
    }

    @Test
    public void shouldRunJobWithJobOperatorBeanOfRegistryAsJobLauncher() throws Exception {
        // a JobOperator bean in the registry (as in Spring Boot) is not used as jobOperator: the job is run with
        // JobLauncher.run, which uses the headers as job parameters
        JobOperator jobOperator = jobOperator();
        registry.bind("jobOperator", jobOperator);
        addRoute("spring-batch:mockJob");
        camelContext.start();

        Object body;
        try (ProducerTemplate template = camelContext.createProducerTemplate()) {
            body = template.requestBodyAndHeader("direct:start", "Start the job", "foo", "bar");
        }

        assertSame(jobExecution, body);
        ArgumentCaptor<JobParameters> captor = ArgumentCaptor.forClass(JobParameters.class);
        verify(jobOperator).run(eq(job), captor.capture());
        assertEquals("bar", captor.getValue().getString("foo"));
        verify(jobOperator, never()).start(any(Job.class), any(JobParameters.class));
        assertNull(camelContext.getComponent("spring-batch", SpringBatchComponent.class).getJobOperator());
        assertNull(camelContext.getEndpoint("spring-batch:mockJob", SpringBatchEndpoint.class).getJobOperator());
    }

    @Test
    public void shouldRunJobWithJobLauncherNamedBeanOverJobOperatorBean() throws Exception {
        JobOperator jobOperator = jobOperator();
        JobLauncher jobLauncher = mock(JobLauncher.class);
        when(jobLauncher.run(eq(job), any(JobParameters.class))).thenReturn(jobExecution);
        registry.bind("jobOperator", jobOperator);
        registry.bind("jobLauncher", jobLauncher);

        Object body = sendTo("spring-batch:mockJob");

        assertSame(jobExecution, body);
        verify(jobLauncher).run(eq(job), any(JobParameters.class));
        verify(jobOperator, never()).start(any(Job.class), any(JobParameters.class));
        verify(jobOperator, never()).run(any(Job.class), any(JobParameters.class));
    }

    @Test
    public void shouldPassHeadersAsJobParametersToJobOperator() throws Exception {
        JobOperator jobOperator = jobOperator();
        registry.bind("myJobOperator", jobOperator);
        addRoute("spring-batch:mockJob?jobOperator=#myJobOperator");
        camelContext.start();

        try (ProducerTemplate template = camelContext.createProducerTemplate()) {
            template.sendBodyAndHeader("direct:start", "Start the job", "foo", "bar");
        }

        ArgumentCaptor<JobParameters> captor = ArgumentCaptor.forClass(JobParameters.class);
        verify(jobOperator).start(eq(job), captor.capture());
        assertEquals("bar", captor.getValue().getString("foo"));
    }

    @Test
    public void shouldRunJobWithJobLauncherOnlyConfigured() throws Exception {
        JobLauncher jobLauncher = mock(JobLauncher.class);
        when(jobLauncher.run(eq(job), any(JobParameters.class))).thenReturn(jobExecution);
        registry.bind("someJobLauncher", jobLauncher);

        Object body = sendTo("spring-batch:mockJob");

        assertSame(jobExecution, body);
        verify(jobLauncher).run(eq(job), any(JobParameters.class));
    }

    @Test
    public void shouldRunJobWithJobLauncherOfEndpointOverJobOperatorOfComponent() throws Exception {
        JobOperator jobOperator = jobOperator();
        JobLauncher jobLauncher = mock(JobLauncher.class);
        when(jobLauncher.run(eq(job), any(JobParameters.class))).thenReturn(jobExecution);
        SpringBatchComponent component = new SpringBatchComponent();
        component.setJobOperator(jobOperator);
        camelContext.addComponent("spring-batch", component);
        registry.bind("myJobLauncher", jobLauncher);

        Object body = sendTo("spring-batch:mockJob?jobLauncher=#myJobLauncher");

        assertSame(jobExecution, body);
        verify(jobLauncher).run(eq(job), any(JobParameters.class));
        verify(jobOperator, never()).start(any(Job.class), any(JobParameters.class));
    }

    private JobOperator jobOperator() throws Exception {
        JobOperator jobOperator = mock(JobOperator.class);
        when(jobOperator.start(any(Job.class), any(JobParameters.class))).thenReturn(jobExecution);
        when(jobOperator.run(any(Job.class), any(JobParameters.class))).thenReturn(jobExecution);
        return jobOperator;
    }

    private Object sendTo(String uri) throws Exception {
        addRoute(uri);
        camelContext.start();
        try (ProducerTemplate template = camelContext.createProducerTemplate()) {
            return template.requestBody("direct:start", "Start the job");
        }
    }

    private void addRoute(String uri) throws Exception {
        camelContext.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to(uri);
            }
        });
    }
}
