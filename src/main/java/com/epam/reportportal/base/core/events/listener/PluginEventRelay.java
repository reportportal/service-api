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

package com.epam.reportportal.base.core.events.listener;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Delivers an event to plugin listeners after the enclosing transaction commits, on {@code domainEventExecutor}.
 * Plugins add their listeners straight to the application event multicaster, so an event published inside a
 * transaction would run plugin code (often a call to an external system) inside that transaction, and an exception in
 * it would roll the change back. Publish {@link AfterCommit} instead of the event itself.
 *
 * <p>{@code fallbackExecution = true} also delivers it when there is no active transaction.
 */
@Component
@RequiredArgsConstructor
public class PluginEventRelay {

  private final ApplicationEventPublisher eventPublisher;

  /**
   * Wrapper that holds a plugin event until the transaction commits.
   *
   * @param event Event to deliver to plugin listeners
   */
  public record AfterCommit(Object event) {

  }

  @Async(value = "domainEventExecutor")
  @TransactionalEventListener(fallbackExecution = true)
  public void relay(AfterCommit message) {
    eventPublisher.publishEvent(message.event());
  }
}
