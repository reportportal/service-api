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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.commons.template.TemplateEngine;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationRepository;
import com.epam.reportportal.base.infrastructure.net.GuardedSocketFactory;
import com.epam.reportportal.base.infrastructure.net.OutboundAddressGuard;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.EmailSettingsEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.IntegrationGroupEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.Integration;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationParams;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Lists;
import jakarta.mail.MessagingException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import org.jasypt.util.text.BasicTextEncryptor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
@ExtendWith(MockitoExtension.class)
class MailServiceFactoryTest {

  @Mock
  private TemplateEngine templateEngine;

  @Mock
  private IntegrationRepository integrationRepository;

  @Mock
  private IntegrationTypeRepository integrationTypeRepository;

  private Integration integration = mock(Integration.class);

  private IntegrationType integrationType = mock(IntegrationType.class);

  private EmailService emailService = mock(EmailService.class);

  private IntegrationParams integrationParams = mock(IntegrationParams.class);

  private BasicTextEncryptor basicTextEncryptor;

  private MailServiceFactory mailServiceFactory;

  @BeforeEach
  void setUp() {
    basicTextEncryptor = new BasicTextEncryptor();
    basicTextEncryptor.setPassword("123");
    mailServiceFactory = new MailServiceFactory(templateEngine, basicTextEncryptor,
        integrationRepository, integrationTypeRepository,
        new com.epam.reportportal.base.infrastructure.net.OutboundAddressGuard("", false));
  }

  @Test
  void shouldThrowWhenIntegrationIsNull() {

    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> mailServiceFactory.getEmailService(null));
    assertEquals("Impossible interact with integration. Integration should be not null.",
        exception.getMessage());
  }

  @Test
  void shouldReturnEmptyWhenIntegrationIsDisabled() {

    when(integration.isEnabled()).thenReturn(false);

    Optional<EmailService> emailService = mailServiceFactory.getEmailService(integration);

    Assertions.assertFalse(emailService.isPresent());
  }

  @Test
  void shouldReturnEmptyWhenIntegrationParamsAreEmpty() {

    when(integration.isEnabled()).thenReturn(true);
    when(integration.getParams()).thenReturn(integrationParams);
    when(integrationParams.getParams()).thenReturn(null);

    Optional<EmailService> emailService = mailServiceFactory.getEmailService(integration);

    Assertions.assertFalse(emailService.isPresent());
  }

  @Test
  void shouldReturnEmailServiceWithAuthParamsWhenEnabled() {

    Map<String, Object> config = ImmutableMap.<String, Object>builder()
        .put(EmailSettingsEnum.AUTH_ENABLED.getAttribute(), true)
        .put(EmailSettingsEnum.STAR_TLS_ENABLED.getAttribute(), true)
        .put(EmailSettingsEnum.USERNAME.getAttribute(), "user")
        .put(EmailSettingsEnum.PASSWORD.getAttribute(), basicTextEncryptor.encrypt("password"))
        .build();

    when(integration.isEnabled()).thenReturn(true);
    when(integration.getParams()).thenReturn(integrationParams);
    when(integrationParams.getParams()).thenReturn(config);

    Optional<EmailService> emailService = mailServiceFactory.getEmailService(integration);

    Assertions.assertTrue(emailService.isPresent());

    EmailService service = emailService.get();

    Assertions.assertEquals("password", service.getPassword());
    Assertions.assertEquals("user", service.getUsername());
    Properties javaMailProperties = service.getJavaMailProperties();
    Boolean startTlsEnabled = (Boolean) javaMailProperties.get("mail.smtp.starttls.enable");
    Assertions.assertTrue(startTlsEnabled);

  }

  @Test
  void shouldRequireStartTlsWithServerIdentityCheckWhenStartTlsEnabled() {

    Map<String, Object> config = ImmutableMap.<String, Object>builder()
        .put(EmailSettingsEnum.AUTH_ENABLED.getAttribute(), true)
        .put(EmailSettingsEnum.STAR_TLS_ENABLED.getAttribute(), true)
        .put(EmailSettingsEnum.USERNAME.getAttribute(), "user")
        .put(EmailSettingsEnum.PASSWORD.getAttribute(), basicTextEncryptor.encrypt("password"))
        .build();

    when(integration.isEnabled()).thenReturn(true);
    when(integration.getParams()).thenReturn(integrationParams);
    when(integrationParams.getParams()).thenReturn(config);

    Optional<EmailService> emailServiceOptional = mailServiceFactory.getEmailService(integration);

    Assertions.assertTrue(emailServiceOptional.isPresent());

    Properties javaMailProperties = emailServiceOptional.get().getJavaMailProperties();
    Assertions.assertEquals(true, javaMailProperties.get("mail.smtp.starttls.enable"));
    Assertions.assertEquals(true, javaMailProperties.get("mail.smtp.starttls.required"));
    Assertions.assertEquals(true, javaMailProperties.get("mail.smtp.ssl.checkserveridentity"));
  }

  @Test
  void shouldReturnEmailServiceWithoutAuthParamsWhenDisabled() {

    Map<String, Object> config = ImmutableMap.<String, Object>builder()
        .put(EmailSettingsEnum.STAR_TLS_ENABLED.getAttribute(), true)
        .put(EmailSettingsEnum.USERNAME.getAttribute(), "user")
        .put(EmailSettingsEnum.PASSWORD.getAttribute(), basicTextEncryptor.encrypt("password"))
        .build();

    when(integration.isEnabled()).thenReturn(true);
    when(integration.getParams()).thenReturn(integrationParams);
    when(integrationParams.getParams()).thenReturn(config);

    Optional<EmailService> emailService = mailServiceFactory.getEmailService(integration);

    Assertions.assertTrue(emailService.isPresent());

    EmailService service = emailService.get();

    Assertions.assertNull(service.getPassword());
    Assertions.assertNull(service.getUsername());
    Properties javaMailProperties = service.getJavaMailProperties();
    Boolean startTlsEnabled = (Boolean) javaMailProperties.get("mail.smtp.starttls.enable");
    Assertions.assertFalse(startTlsEnabled);

  }

  @Test
  void shouldReturnEmailServiceWithSslEnabled() {

    Map<String, Object> config = ImmutableMap.<String, Object>builder()
        .put(EmailSettingsEnum.AUTH_ENABLED.getAttribute(), true)
        .put(EmailSettingsEnum.SSL_ENABLED.getAttribute(), true)
        .put(EmailSettingsEnum.USERNAME.getAttribute(), "user")
        .put(EmailSettingsEnum.PASSWORD.getAttribute(), basicTextEncryptor.encrypt("password"))
        .build();

    when(integration.isEnabled()).thenReturn(true);
    when(integration.getParams()).thenReturn(integrationParams);
    when(integrationParams.getParams()).thenReturn(config);

    Optional<EmailService> emailService = mailServiceFactory.getEmailService(integration);

    Assertions.assertTrue(emailService.isPresent());

    EmailService service = emailService.get();

    Assertions.assertEquals("password", service.getPassword());
    Assertions.assertEquals("user", service.getUsername());
    Properties javaMailProperties = service.getJavaMailProperties();
    Assertions.assertEquals(true, javaMailProperties.get("mail.smtp.ssl.enable"));
    Assertions.assertEquals(true, javaMailProperties.get("mail.smtp.ssl.checkserveridentity"));
    // TLS is layered over the guarded socket, so SSL connections are validated at connect time too.
    Assertions.assertInstanceOf(GuardedSocketFactory.class,
        javaMailProperties.get("mail.smtp.socketFactory"));

  }

  @Test
  void getDefaultEmailServiceWithoutConnectionCheckPositive() {

    when(integrationType.getId()).thenReturn(1L);
    when(integrationTypeRepository.findAllByIntegrationGroup(
        IntegrationGroupEnum.NOTIFICATION)).thenReturn(Lists.newArrayList(
        integrationType));
    when(integration.isEnabled()).thenReturn(true);
    when(integration.getType()).thenReturn(integrationType);
    when(integration.getType().isEnabled()).thenReturn(true);
    when(integrationRepository.findAllGlobalInIntegrationTypeIds(any())).thenReturn(
        Lists.newArrayList(integration));

    Map<String, Object> config = ImmutableMap.<String, Object>builder()
        .put(EmailSettingsEnum.AUTH_ENABLED.getAttribute(), true)
        .put(EmailSettingsEnum.SSL_ENABLED.getAttribute(), true)
        .put(EmailSettingsEnum.USERNAME.getAttribute(), "user")
        .put(EmailSettingsEnum.PASSWORD.getAttribute(), basicTextEncryptor.encrypt("password"))
        .build();

    when(integration.getParams()).thenReturn(integrationParams);
    when(integrationParams.getParams()).thenReturn(config);

    mailServiceFactory.getDefaultEmailService(false);
  }

  @Test
  void testConnectionPositive() throws MessagingException {

    doNothing().when(emailService).testConnection();

    mailServiceFactory.checkConnection(emailService);
  }

  @Test
  void testConnectionWithNullEmailService() {

    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> mailServiceFactory.checkConnection(null));

    Assertions.assertEquals(
        "Email server is not configured or configuration is incorrect. Please configure email server in ReportPortal settings.",
        exception.getMessage()
    );
  }

  @Test
  void testConnectionNegative() throws MessagingException {

    doThrow(new MessagingException()).when(emailService).testConnection();

    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> mailServiceFactory.checkConnection(emailService)
    );

    Assertions.assertEquals(
        "Email server is not configured or configuration is incorrect. Please configure email server in ReportPortal settings.",
        exception.getMessage()
    );
  }


  @Test
  void missingHostIsCheckedAsTheLocalhostMailWouldConnectTo() {
    MailServiceFactory strict = new MailServiceFactory(templateEngine, basicTextEncryptor,
        integrationRepository, integrationTypeRepository, new OutboundAddressGuard("", true));
    Map<String, Object> config = ImmutableMap.<String, Object>builder()
        .put(EmailSettingsEnum.AUTH_ENABLED.getAttribute(), false)
        .put(EmailSettingsEnum.PORT.getAttribute(), 25)
        .build();
    when(integration.isEnabled()).thenReturn(true);
    when(integration.getParams()).thenReturn(integrationParams);
    when(integrationParams.getParams()).thenReturn(config);

    assertThrows(ReportPortalException.class, () -> strict.getEmailService(integration));
  }

  @Test
  void missingHostDefaultsToLocalhostWhenPrivateNetworksAreAllowed() {
    Map<String, Object> config = ImmutableMap.<String, Object>builder()
        .put(EmailSettingsEnum.AUTH_ENABLED.getAttribute(), false)
        .build();
    when(integration.isEnabled()).thenReturn(true);
    when(integration.getParams()).thenReturn(integrationParams);
    when(integrationParams.getParams()).thenReturn(config);

    EmailService service = mailServiceFactory.getEmailService(integration).orElseThrow();

    assertEquals("localhost", service.getHost());
    Assertions.assertInstanceOf(GuardedSocketFactory.class,
        service.getJavaMailProperties().get("mail.smtp.socketFactory"));
  }

  @Test
  void smtpConnectionGoesThroughTheGuardAtConnectTime() throws Exception {
    AtomicInteger connectTimeChecks = new AtomicInteger();
    OutboundAddressGuard countingGuard = new OutboundAddressGuard("", false) {
      @Override
      public InetAddress[] resolveAllowed(String host) throws UnknownHostException {
        connectTimeChecks.incrementAndGet();
        return super.resolveAllowed(host);
      }
    };
    MailServiceFactory factory = new MailServiceFactory(templateEngine, basicTextEncryptor,
        integrationRepository, integrationTypeRepository, countingGuard);

    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      Thread smtp = new Thread(() -> answerSmtp(server));
      smtp.setDaemon(true);
      smtp.start();

      Map<String, Object> config = ImmutableMap.<String, Object>builder()
          .put(EmailSettingsEnum.HOST.getAttribute(), "localhost")
          .put(EmailSettingsEnum.PORT.getAttribute(), server.getLocalPort())
          .put(EmailSettingsEnum.AUTH_ENABLED.getAttribute(), false)
          .build();
      when(integration.isEnabled()).thenReturn(true);
      when(integration.getParams()).thenReturn(integrationParams);
      when(integrationParams.getParams()).thenReturn(config);

      factory.getEmailService(integration).orElseThrow().testConnection();
    }

    assertEquals(1, connectTimeChecks.get());
  }

  private static void answerSmtp(ServerSocket server) {
    try (Socket client = server.accept();
        BufferedReader in = new BufferedReader(
            new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
        Writer out = new OutputStreamWriter(client.getOutputStream(), StandardCharsets.US_ASCII)) {
      out.write("220 localhost ESMTP\r\n");
      out.flush();
      String line;
      while ((line = in.readLine()) != null) {
        String command = line.toUpperCase(Locale.ROOT);
        if (command.startsWith("EHLO")) {
          out.write("250 localhost\r\n");
        } else if (command.startsWith("QUIT")) {
          out.write("221 bye\r\n");
          out.flush();
          return;
        } else {
          out.write("250 OK\r\n");
        }
        out.flush();
      }
    } catch (IOException ignored) {
      // the test fails on the client side if the conversation breaks
    }
  }
}
