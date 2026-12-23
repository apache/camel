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

import java.util.Date;
import java.util.Map;

import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.DefaultProducer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.configuration.JobRegistry;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.JobOperator;

/**
 * Spring Batch Producer triggering the execution of the jobs.
 */
public class SpringBatchProducer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(SpringBatchProducer.class);

    private final JobOperator jobOperator;
    private final JobLauncher jobLauncher;
    private final Job job;
    private final JobRegistry jobRegistry;

    /**
     * Creates the producer. The job is started with the jobOperator when it is set, else it is run with the
     * jobLauncher.
     */
    public SpringBatchProducer(SpringBatchEndpoint endpoint, JobOperator jobOperator, JobLauncher jobLauncher, Job job,
                               JobRegistry jobRegistry) {
        super(endpoint);
        this.job = job;
        this.jobOperator = jobOperator;
        this.jobLauncher = jobLauncher;
        this.jobRegistry = jobRegistry;
    }

    /**
     * @deprecated use {@link #SpringBatchProducer(SpringBatchEndpoint, JobOperator, JobLauncher, Job, JobRegistry)}
     */
    @Deprecated
    public SpringBatchProducer(SpringBatchEndpoint endpoint, JobLauncher jobLauncher, Job job, JobRegistry jobRegistry) {
        this(endpoint, null, jobLauncher, job, jobRegistry);
    }

    @Override
    public SpringBatchEndpoint getEndpoint() {
        return (SpringBatchEndpoint) super.getEndpoint();
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        JobParameters jobParameters = prepareJobParameters(exchange.getIn().getHeaders());
        // the job name header is only used when the endpoint is configured with jobFromHeader=true
        String messageJobName
                = getEndpoint().isJobFromHeader() ? jobParameters.getString(SpringBatchConstants.JOB_NAME) : null;

        Job job2run = this.job;

        if (messageJobName != null) {
            if (jobRegistry != null) {
                job2run = jobRegistry.getJob(messageJobName);
            }
            if (job2run == null) {
                job2run = CamelContextHelper.mandatoryLookup(getEndpoint().getCamelContext(), messageJobName, Job.class);
            }
        }

        if (job2run == null) {
            String msg;
            if (getEndpoint().isJobFromHeader()) {
                msg = "The header " + SpringBatchConstants.JOB_NAME
                      + " with the name of the job to launch is required, as the endpoint has jobFromHeader=true";
            } else {
                msg = "No job to launch, as the endpoint has no jobName";
            }
            exchange.setException(new CamelExchangeException(msg, exchange));
            return;
        }

        JobExecution jobExecution;
        if (jobOperator != null) {
            jobExecution = jobOperator.start(job2run, jobParameters);
        } else {
            jobExecution = jobLauncher.run(job2run, jobParameters);
        }
        // the headers stay as they were, only the body is the job execution
        exchange.getMessage().setBody(jobExecution);
    }

    /**
     * Helper method converting the Camel message headers into the Spring Batch parameters map. Date, Long and Double
     * header values are converted to the appropriate types. All the other header values are converted to string
     * representation. Headers with a null value are skipped.
     *
     * @param  headers Camel message header to be converted
     * @return         Camel message headers converted into the Spring Batch parameters map
     */
    protected JobParameters prepareJobParameters(Map<String, Object> headers) {
        JobParametersBuilder parametersBuilder = new JobParametersBuilder();
        for (Map.Entry<String, Object> headerEntry : headers.entrySet()) {
            String headerKey = headerEntry.getKey();
            Object headerValue = headerEntry.getValue();
            if (headerValue instanceof Date) {
                parametersBuilder.addDate(headerKey, (Date) headerValue);
            } else if (headerValue instanceof Long) {
                parametersBuilder.addLong(headerKey, (Long) headerValue);
            } else if (headerValue instanceof Double) {
                parametersBuilder.addDouble(headerKey, (Double) headerValue);
            } else if (headerValue != null) {
                parametersBuilder.addString(headerKey, headerValue.toString());
            }
            // a header with a null value is skipped, as Spring Batch does not accept a job parameter without a value
        }
        JobParameters jobParameters = parametersBuilder.toJobParameters();
        LOG.debug("Prepared parameters for Spring Batch job: {}", jobParameters);
        return jobParameters;
    }

}
