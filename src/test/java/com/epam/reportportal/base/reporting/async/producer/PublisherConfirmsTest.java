package com.epam.reportportal.base.reporting.async.producer;

import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static com.epam.reportportal.base.infrastructure.persistence.util.MembershipUtils.rpUserToMembership;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.StartLaunchRQ;
import com.epam.reportportal.base.reporting.async.config.RequestType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitOperations;
import org.springframework.amqp.rabbit.core.RabbitOperations.OperationsCallback;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

@ExtendWith(MockitoExtension.class)
class PublisherConfirmsTest {

  @Mock
  RabbitOperations operations;

  @Mock
  RabbitTemplate rabbitTemplate;

  @Test
  void confirmedMessagePasses() {
    when(operations.waitForConfirms(anyLong())).thenReturn(true);

    assertDoesNotThrow(
        () -> PublisherConfirms.waitForConfirms(operations, RequestType.LOG, "log-uuid"));
  }

  @Test
  void nackedMessageFails() {
    when(operations.waitForConfirms(anyLong())).thenReturn(false);

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> PublisherConfirms.waitForConfirms(operations, RequestType.LOG, "log-uuid"));

    assertEquals(ErrorType.UNCLASSIFIED_REPORT_PORTAL_ERROR, exception.getErrorType());
    assertEquals("Unclassified Report Portal Error. The message broker rejected (nack) the LOG "
            + "request for 'log-uuid', so it was not saved. Retry the request.",
        exception.getMessage());
  }

  @Test
  @SuppressWarnings("unchecked")
  void startLaunchFailsWhenBrokerRejectsMessage() {
    when(operations.waitForConfirms(anyLong())).thenReturn(false);
    when(rabbitTemplate.invoke(any())).thenAnswer(
        invocation -> ((OperationsCallback<Object>) invocation.getArgument(0)).doInRabbit(
            operations));
    LaunchStartProducer producer = new LaunchStartProducer(rabbitTemplate, null);
    ReportPortalUser user = getRpUser("test", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, 1L);

    assertThrows(ReportPortalException.class,
        () -> producer.startLaunch(user, rpUserToMembership(user), new StartLaunchRQ()));
  }
}
