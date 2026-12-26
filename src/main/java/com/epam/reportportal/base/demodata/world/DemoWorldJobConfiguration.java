/*
 * Copyright 2026 EPAM Systems
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.reportportal.base.demodata.world;

import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * The executor of demo world jobs: one thread (one job at a time per instance) and a short bounded queue. A full queue
 * rejects the job ({@link ThreadPoolExecutor.AbortPolicy}), so the caller gets an error instead of a job that never
 * runs.
 */
@Configuration
public class DemoWorldJobConfiguration {

  /**
   * Name of the executor bean.
   */
  public static final String EXECUTOR = "demoWorldJobExecutor";

  /**
   * @param queueCapacity jobs that may wait while one runs
   * @return the executor
   */
  @Bean(name = EXECUTOR)
  public ThreadPoolTaskExecutor demoWorldJobExecutor(
      @Value("${rp.environment.variable.demo.job.queue-capacity:4}") int queueCapacity) {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(1);
    executor.setMaxPoolSize(1);
    executor.setQueueCapacity(queueCapacity);
    executor.setThreadNamePrefix("demo-world-job-");
    executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
    executor.setWaitForTasksToCompleteOnShutdown(false);
    return executor;
  }
}
