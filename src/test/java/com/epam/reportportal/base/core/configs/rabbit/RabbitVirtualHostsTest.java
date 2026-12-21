package com.epam.reportportal.base.core.configs.rabbit;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rabbitmq.http.client.Client;
import com.rabbitmq.http.client.domain.VhostInfo;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RabbitVirtualHostsTest {

  @Mock
  private Client client;

  @Test
  void existingVirtualHostIsNotCreated() {
    VhostInfo analyzer = new VhostInfo();
    analyzer.setName("analyzer");
    when(client.getVhosts()).thenReturn(List.of(analyzer));

    RabbitVirtualHosts.createIfMissing(client, "analyzer");

    verify(client, never()).createVhost("analyzer");
  }

  @Test
  void missingVirtualHostIsCreated() {
    VhostInfo other = new VhostInfo();
    other.setName("/");
    when(client.getVhosts()).thenReturn(List.of(other));

    RabbitVirtualHosts.createIfMissing(client, "analyzer");

    verify(client).createVhost("analyzer");
  }
}
