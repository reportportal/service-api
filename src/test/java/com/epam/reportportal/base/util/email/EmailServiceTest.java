/*
 * Copyright 2019 EPAM Systems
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

package com.epam.reportportal.base.util.email;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.commons.template.TemplateEngine;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.LaunchModeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.LaunchAttribute;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.LaunchStatistics;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectIssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.statistics.StatisticsField;
import com.google.common.collect.Sets;
import jakarta.mail.Message.RecipientType;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.MimeMessagePreparator;

/**
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
class EmailServiceTest {

  private TemplateEngine templateEngine = mock(TemplateEngine.class);

  private EmailService emailService = new EmailService(new Properties());

  @BeforeEach
  void setUp() {
    emailService.setTemplateEngine(templateEngine);
  }

  @Test
  void prepareLaunchTest() {

    when(templateEngine.merge(any(String.class), any(Map.class))).thenReturn("EMAIL MESSAGE");

    ProjectIssueType projectIssueType = new ProjectIssueType();
    IssueType issueType = new IssueType();
    issueType.setLocator("pb001");
    issueType.setLongName("ProductBug");
    projectIssueType.setIssueType(issueType);

    String url = emailService.mergeFinishLaunchText("url", getLaunch(),
        Sets.newHashSet(projectIssueType));

    System.out.println(url);
  }

  /**
   * An email integration with SMTP authentication off and no sender address (no "from" parameter) has neither a sender
   * nor a username. The message is still prepared, without an explicit From header, instead of failing with a
   * NullPointerException.
   */
  @Test
  void messageWithoutSenderAndUsernameIsPrepared() {
    when(templateEngine.merge(any(String.class), any(Map.class))).thenReturn("EMAIL MESSAGE");
    EmailService service = spy(new EmailService(new Properties()));
    service.setTemplateEngine(templateEngine);
    MimeMessage[] sent = new MimeMessage[1];
    doAnswer(invocation -> {
      sent[0] = service.createMimeMessage();
      ((MimeMessagePreparator) invocation.getArgument(0)).prepare(sent[0]);
      return null;
    }).when(service).send(any(MimeMessagePreparator.class));

    assertDoesNotThrow(() -> service.sendRestorePasswordEmail("subject",
        new String[] {"user@example.com"}, "http://localhost", "user"));
    assertDoesNotThrow(() -> assertArrayEquals(new InternetAddress[] {new InternetAddress("user@example.com")},
        sent[0].getRecipients(RecipientType.TO)));
  }

  /**
   * The password-restore link is built only from {@code rp.ui.base-url}; the mail integration's {@code rpHost} must not
   * replace its scheme, host or port. Other e-mails keep the {@code rpHost} override.
   */
  @Test
  void restorePasswordLinkIsNotRewrittenByIntegrationRpHost() {
    when(templateEngine.merge(any(String.class), any(Map.class))).thenReturn("EMAIL MESSAGE");
    EmailService service = preparingSpy();
    service.setRpHost("https://legacy.example:8443");

    service.sendRestorePasswordEmail("subject", new String[] {"user@example.com"},
        "https://public.example/ui/#login?reset=abc", "user");
    service.sendCreateUserConfirmationEmail("subject", new String[] {"user@example.com"},
        "https://public.example/ui/#login");

    assertEquals("https://public.example/ui/#login?reset=abc",
        mergedModel("restore-password-template.ftl").get("url"));
    assertEquals("https://legacy.example:8443/ui/#login",
        mergedModel("registration-template.ftl").get("url"));
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> mergedModel(String template) {
    ArgumentCaptor<Map<String, Object>> model = ArgumentCaptor.forClass(Map.class);
    verify(templateEngine).merge(eq(template), model.capture());
    return model.getValue();
  }

  private EmailService preparingSpy() {
    EmailService service = spy(new EmailService(new Properties()));
    service.setTemplateEngine(templateEngine);
    doAnswer(invocation -> {
      ((MimeMessagePreparator) invocation.getArgument(0)).prepare(service.createMimeMessage());
      return null;
    }).when(service).send(any(MimeMessagePreparator.class));
    return service;
  }

  private Launch getLaunch() {
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setHasRetries(false);
    launch.setStatus(StatusEnum.PASSED);
    launch.setProjectId(1L);
    launch.setStartTime(Instant.now());
    launch.setEndTime(Instant.now().plus(5L, ChronoUnit.MINUTES));
    launch.setName("Launch name");
    launch.setMode(LaunchModeEnum.DEFAULT);
    launch.setNumber(1L);
    launch.setDescription("description");
    launch.setAttributes(Sets.newHashSet(new LaunchAttribute("key", "value", false)));
    StatisticsField statisticsField = new StatisticsField("statistics$executions$total");
    LaunchStatistics statistics = new LaunchStatistics(statisticsField, 1);
    launch.setStatistics(Sets.newHashSet(statistics));
    return launch;
  }

}
