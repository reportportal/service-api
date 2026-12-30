/*
 * Copyright 2025 EPAM Systems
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

package com.epam.reportportal.base.core.configs;

import com.epam.reportportal.base.core.log.impl.SaveLogBinaryDataTaskAsync;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Scope;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Configs for beans related to job execution
 *
 * @author Andrei Varabyeu
 */
@Configuration
@EnableAsync
public class ExecutorConfiguration {

  @Bean
  @Primary
  public TaskScheduler taskScheduler() {
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(5);
    scheduler.setThreadNamePrefix("default-task-sched");
    scheduler.setWaitForTasksToCompleteOnShutdown(true);
    return scheduler;
  }

  @Bean(name = "saveLogsTaskExecutor")
  public TaskExecutor saveLogsTaskExecutor(
      @Value("${rp.environment.variable.executor.pool.save-logs.core}") Integer corePoolSize,
      @Value("${rp.environment.variable.executor.pool.save-logs.max}") Integer maxPoolSize,
      @Value("${rp.environment.variable.executor.pool.save-logs.queue}") Integer queueCapacity) {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(corePoolSize);
    executor.setMaxPoolSize(maxPoolSize);
    executor.setQueueCapacity(queueCapacity);
    executor.setAllowCoreThreadTimeOut(true);
    executor.setThreadNamePrefix("logs-task-exec");
    executor.setRejectedExecutionHandler(
        new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
    return executor;
  }

  @Bean
  @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
  public SaveLogBinaryDataTaskAsync saveLogBinaryDataTaskAsync() {
    return new SaveLogBinaryDataTaskAsync();
  }

  @EnableScheduling
  public static class SchedulingConfiguration {

  }

  @Bean(name = "logIndexTaskExecutor")
  public TaskExecutor logIndexTaskExecutor(
      @Value("${rp.environment.variable.executor.pool.log-index.core}") Integer corePoolSize,
      @Value("${rp.environment.variable.executor.pool.log-index.max}") Integer maxPoolSize,
      @Value("${rp.environment.variable.executor.pool.log-index.queue}") Integer queueCapacity) {
    final ThreadPoolTaskExecutor threadPoolTaskExecutor = new ThreadPoolTaskExecutor();
    threadPoolTaskExecutor.setCorePoolSize(corePoolSize);
    threadPoolTaskExecutor.setMaxPoolSize(maxPoolSize);
    threadPoolTaskExecutor.setQueueCapacity(queueCapacity);
    threadPoolTaskExecutor.setAllowCoreThreadTimeOut(true);
    threadPoolTaskExecutor.setThreadNamePrefix("log-index-exec");
    threadPoolTaskExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy());
    return threadPoolTaskExecutor;
  }

  @Bean(name = "autoAnalyzeTaskExecutor")
  public TaskExecutor autoAnalyzeTaskExecutor(
      @Value("${rp.environment.variable.executor.pool.auto-analyze.core}") Integer corePoolSize,
      @Value("${rp.environment.variable.executor.pool.auto-analyze.max}") Integer maxPoolSize,
      @Value("${rp.environment.variable.executor.pool.auto-analyze.queue}") Integer queueCapacity) {
    final ThreadPoolTaskExecutor threadPoolTaskExecutor = new ThreadPoolTaskExecutor();
    threadPoolTaskExecutor.setCorePoolSize(corePoolSize);
    threadPoolTaskExecutor.setMaxPoolSize(maxPoolSize);
    threadPoolTaskExecutor.setQueueCapacity(queueCapacity);
    threadPoolTaskExecutor.setAllowCoreThreadTimeOut(true);
    threadPoolTaskExecutor.setThreadNamePrefix("auto-analyze-exec");
    threadPoolTaskExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy());
    return threadPoolTaskExecutor;
  }

  @Bean(name = "widgetViewExecutor")
  public TaskExecutor healthCheckTableExecutor(
      @Value("${rp.environment.variable.executor.pool.widget-view.core}") Integer corePoolSize,
      @Value("${rp.environment.variable.executor.pool.widget-view.max}") Integer maxPoolSize,
      @Value("${rp.environment.variable.executor.pool.widget-view.queue}") Integer queueCapacity) {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(corePoolSize);
    executor.setMaxPoolSize(maxPoolSize);
    executor.setQueueCapacity(queueCapacity);
    executor.setAllowCoreThreadTimeOut(true);
    executor.setThreadNamePrefix("generate-widget-view-task");
    executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
    return executor;
  }

  @Bean(name = "logClusterExecutor")
  public TaskExecutor logClusterExecutor(
      @Value("${rp.environment.variable.executor.pool.log-cluster.core}") Integer corePoolSize,
      @Value("${rp.environment.variable.executor.pool.log-cluster.max}") Integer maxPoolSize,
      @Value("${rp.environment.variable.executor.pool.log-cluster.queue}") Integer queueCapacity) {
    final ThreadPoolTaskExecutor threadPoolTaskExecutor = new ThreadPoolTaskExecutor();
    threadPoolTaskExecutor.setCorePoolSize(corePoolSize);
    threadPoolTaskExecutor.setMaxPoolSize(maxPoolSize);
    threadPoolTaskExecutor.setQueueCapacity(queueCapacity);
    threadPoolTaskExecutor.setAllowCoreThreadTimeOut(true);
    threadPoolTaskExecutor.setThreadNamePrefix("log-cluster-exec");
    threadPoolTaskExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy());
    return threadPoolTaskExecutor;
  }

  @Bean(name = "eventListenerExecutor")
  public TaskExecutor eventListenerExecutor(
      @Value("${rp.environment.variable.executor.pool.event-listener.core}") Integer corePoolSize,
      @Value("${rp.environment.variable.executor.pool.event-listener.max}") Integer maxPoolSize,
      @Value("${rp.environment.variable.executor.pool.event-listener.queue}")
      Integer queueCapacity) {
    final ThreadPoolTaskExecutor threadPoolTaskExecutor = new ThreadPoolTaskExecutor();
    threadPoolTaskExecutor.setCorePoolSize(corePoolSize);
    threadPoolTaskExecutor.setMaxPoolSize(maxPoolSize);
    threadPoolTaskExecutor.setQueueCapacity(queueCapacity);
    threadPoolTaskExecutor.setAllowCoreThreadTimeOut(true);
    threadPoolTaskExecutor.setThreadNamePrefix("event-listener-exec");
    threadPoolTaskExecutor.setRejectedExecutionHandler(
        new LoggingDiscardPolicy("eventListenerExecutor"));
    return threadPoolTaskExecutor;
  }

  /**
   * Analyzer index updates of items whose status was changed after their finish, sent after the commit
   * ({@link com.epam.reportportal.base.core.analyzer.auto.impl.ItemIndexAfterCommit}). Kept apart from
   * {@code eventListenerExecutor}: a burst of late finishes, or a slow RabbitMQ management, must not delay or drop
   * the other per-item events. When saturated the task is dropped with a WARN, never run by the request thread.
   */
  @Bean(name = "itemIndexExecutor")
  public TaskExecutor itemIndexExecutor(
      @Value("${rp.environment.variable.executor.pool.item-index.core:5}") Integer corePoolSize,
      @Value("${rp.environment.variable.executor.pool.item-index.max:10}") Integer maxPoolSize,
      @Value("${rp.environment.variable.executor.pool.item-index.queue:1000}") Integer queueCapacity) {
    final ThreadPoolTaskExecutor threadPoolTaskExecutor = new ThreadPoolTaskExecutor();
    threadPoolTaskExecutor.setCorePoolSize(corePoolSize);
    threadPoolTaskExecutor.setMaxPoolSize(maxPoolSize);
    threadPoolTaskExecutor.setQueueCapacity(queueCapacity);
    threadPoolTaskExecutor.setAllowCoreThreadTimeOut(true);
    threadPoolTaskExecutor.setThreadNamePrefix("item-index-exec");
    threadPoolTaskExecutor.setRejectedExecutionHandler(new LoggingDiscardPolicy("itemIndexExecutor"));
    return threadPoolTaskExecutor;
  }

  /**
   * Low-volume events that must not be lost (launch finished, domain events, plugin broadcasts). Kept apart from the
   * per-item {@code eventListenerExecutor}; when saturated, the publishing thread runs the task itself, outside its own
   * transaction (see {@link TransactionSuspendingCallerRunsPolicy}).
   */
  @Bean(name = "domainEventExecutor")
  public TaskExecutor domainEventExecutor(
      @Value("${rp.environment.variable.executor.pool.domain-event.core:5}") Integer corePoolSize,
      @Value("${rp.environment.variable.executor.pool.domain-event.max:10}") Integer maxPoolSize,
      @Value("${rp.environment.variable.executor.pool.domain-event.queue:1000}")
      Integer queueCapacity, PlatformTransactionManager transactionManager) {
    final ThreadPoolTaskExecutor threadPoolTaskExecutor = new ThreadPoolTaskExecutor();
    threadPoolTaskExecutor.setCorePoolSize(corePoolSize);
    threadPoolTaskExecutor.setMaxPoolSize(maxPoolSize);
    threadPoolTaskExecutor.setQueueCapacity(queueCapacity);
    threadPoolTaskExecutor.setAllowCoreThreadTimeOut(true);
    threadPoolTaskExecutor.setThreadNamePrefix("domain-event-exec");
    threadPoolTaskExecutor.setRejectedExecutionHandler(
        new TransactionSuspendingCallerRunsPolicy(transactionManager));
    return threadPoolTaskExecutor;
  }

  /**
   * Single-threaded on purpose: plugin loading already runs one plugin at a time
   * ({@link com.epam.reportportal.base.plugin.Pf4jPluginManager#startUp()}), and running several
   * plugin classloaders concurrently would only raise the peak memory this executor is meant to
   * avoid.
   */
  @Bean(name = "pluginStartupExecutor")
  public TaskExecutor pluginStartupExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(1);
    executor.setMaxPoolSize(1);
    executor.setQueueCapacity(1);
    executor.setThreadNamePrefix("plugin-startup-exec");
    executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
    return executor;
  }

}
