package com.epam.reportportal.base.core.events.listener;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.epam.reportportal.base.core.configs.event.publisher.EventPublisherConfig;
import com.epam.reportportal.extension.event.TestItemTicketsChangedEvent;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ApplicationEventMulticaster;
import org.springframework.util.ErrorHandler;

class PluginEventRelayTest {

  private final TestItemTicketsChangedEvent event = new TestItemTicketsChangedEvent(1L, "user", 2L,
      3L, 4L, 5L, "item-uuid", List.of(), List.of());

  @Test
  void relayPublishesWrappedEvent() {
    ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

    new PluginEventRelay(publisher).relay(new PluginEventRelay.AfterCommit(event));

    verify(publisher).publishEvent((Object) event);
  }

  @Test
  void failingPluginListenerIsLoggedNotThrown() {
    ErrorHandler errorHandler = mock(ErrorHandler.class);
    ApplicationEventMulticaster multicaster =
        new EventPublisherConfig(errorHandler).applicationEventMulticaster();
    multicaster.addApplicationListener((ApplicationListener<TestItemTicketsChangedEvent>) it -> {
      throw new IllegalStateException("plugin failure");
    });

    assertDoesNotThrow(() -> multicaster.multicastEvent(event));
    verify(errorHandler).handleError(any(IllegalStateException.class));
  }
}
