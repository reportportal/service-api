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

package com.epam.reportportal.base.ws.controller;

import static com.epam.reportportal.base.OrganizationUtil.TEST_PROJECT_KEY;
import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static com.epam.reportportal.base.infrastructure.persistence.util.MembershipUtils.rpUserToMembership;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.internal.verification.VerificationModeFactory.times;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.epam.reportportal.base.core.log.CreateLogHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import com.epam.reportportal.base.reporting.async.controller.LogAsyncController;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.converter.converters.MultipartJsonConverter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.web.multipart.MultipartFile;

/**
 * @author Konstantin Antipin
 */
@ExtendWith(MockitoExtension.class)
class LogAsyncControllerTest {

  @Mock
  ProjectExtractor projectExtractor;

  @Mock
  CreateLogHandler createLogHandler;

  @Mock
  Validator validator;

  @Mock
  MultipartJsonConverter multipartJsonConverter;

  @Mock
  Part createLogRqPart;

  @InjectMocks
  LogAsyncController logAsyncController;

  @Mock
  HttpServletRequest httpServletRequest;

  @Test
  void createLog() {
    ReportPortalUser user = getRpUser("test", UserRole.ADMINISTRATOR, OrganizationRole.MEMBER, ProjectRole.EDITOR,
        1L);

    SaveLogRQ saveLogRQ = new SaveLogRQ();

    ArgumentCaptor<SaveLogRQ> requestArgumentCaptor = ArgumentCaptor.forClass(SaveLogRQ.class);
    ArgumentCaptor<MultipartFile> fileArgumentCaptor = ArgumentCaptor.forClass(MultipartFile.class);
    ArgumentCaptor<MembershipDetails> projectDetailsArgumentCaptor = ArgumentCaptor.forClass(
        MembershipDetails.class);

    when(projectExtractor.extractMembershipDetails(any(ReportPortalUser.class),
        anyString())).thenReturn(rpUserToMembership(user));

    logAsyncController.createLog(TEST_PROJECT_KEY, saveLogRQ, user);
    verify(createLogHandler).createLog(requestArgumentCaptor.capture(),
        fileArgumentCaptor.capture(), projectDetailsArgumentCaptor.capture());
    verify(validator).validate(requestArgumentCaptor.capture());

    requestArgumentCaptor.getAllValues().forEach(rq -> assertEquals(saveLogRQ, rq));
    assertNull(fileArgumentCaptor.getValue());
    assertEquals(rpUserToMembership(user), projectDetailsArgumentCaptor.getValue());
  }

  @Test
  void createLogEntry() {
    ReportPortalUser user = getRpUser("test", UserRole.ADMINISTRATOR, OrganizationRole.MEMBER, ProjectRole.EDITOR,
        1L);

    SaveLogRQ saveLogRQ = new SaveLogRQ();

    ArgumentCaptor<SaveLogRQ> requestArgumentCaptor = ArgumentCaptor.forClass(SaveLogRQ.class);
    ArgumentCaptor<MultipartFile> fileArgumentCaptor = ArgumentCaptor.forClass(MultipartFile.class);
    ArgumentCaptor<MembershipDetails> projectDetailsArgumentCaptor = ArgumentCaptor.forClass(
        MembershipDetails.class);

    when(projectExtractor.extractMembershipDetails(any(ReportPortalUser.class),
        anyString())).thenReturn(rpUserToMembership(user));

    logAsyncController.createLogEntry(TEST_PROJECT_KEY, saveLogRQ, user);
    verify(createLogHandler).createLog(requestArgumentCaptor.capture(),
        fileArgumentCaptor.capture(), projectDetailsArgumentCaptor.capture());
    verify(validator).validate(requestArgumentCaptor.capture());

    requestArgumentCaptor.getAllValues().forEach(rq -> assertEquals(saveLogRQ, rq));
    assertNull(fileArgumentCaptor.getValue());
    assertEquals(rpUserToMembership(user),
        projectDetailsArgumentCaptor.getValue());
  }

  @Test
  void createLogs() {
    ReportPortalUser user = getRpUser("test", UserRole.ADMINISTRATOR, OrganizationRole.MEMBER, ProjectRole.EDITOR,
        1L);

    SaveLogRQ saveLogRQ = new SaveLogRQ();
    SaveLogRQ[] saveLogRQs = {saveLogRQ, saveLogRQ};

    ArgumentCaptor<SaveLogRQ> requestArgumentCaptor = ArgumentCaptor.forClass(SaveLogRQ.class);
    ArgumentCaptor<MultipartFile> fileArgumentCaptor = ArgumentCaptor.forClass(MultipartFile.class);
    ArgumentCaptor<MembershipDetails> projectDetailsArgumentCaptor = ArgumentCaptor.forClass(
        MembershipDetails.class);

    when(projectExtractor.extractMembershipDetails(any(ReportPortalUser.class),
        anyString())).thenReturn(rpUserToMembership(user));

    when(multipartJsonConverter.convert(createLogRqPart, SaveLogRQ[].class)).thenReturn(saveLogRQs);

    logAsyncController.createLog(TEST_PROJECT_KEY, createLogRqPart, httpServletRequest, user);
    verify(validator, times(4)).validate(requestArgumentCaptor.capture());
    verify(createLogHandler, times(2)).createLog(requestArgumentCaptor.capture(),
        fileArgumentCaptor.capture(), projectDetailsArgumentCaptor.capture());

    assertEquals(6, requestArgumentCaptor.getAllValues().size());
    assertEquals(2, fileArgumentCaptor.getAllValues().size());
    assertEquals(2, projectDetailsArgumentCaptor.getAllValues().size());

    requestArgumentCaptor.getAllValues().forEach(arg -> assertEquals(saveLogRQ, arg));
    fileArgumentCaptor.getAllValues().forEach(Assertions::assertNull);
    projectDetailsArgumentCaptor.getAllValues()
        .forEach(arg -> assertEquals(rpUserToMembership(user), arg));
  }

  @Test
  void createLogsWritesFailedElementToServerLogOnOneLine() {
    ReportPortalUser user = getRpUser("test", UserRole.ADMINISTRATOR, OrganizationRole.MEMBER, ProjectRole.EDITOR,
        1L);
    SaveLogRQ saveLogRQ = new SaveLogRQ();
    when(multipartJsonConverter.convert(createLogRqPart, SaveLogRQ[].class)).thenReturn(new SaveLogRQ[]{saveLogRQ});
    when(projectExtractor.extractMembershipDetails(any(ReportPortalUser.class), anyString()))
        .thenReturn(rpUserToMembership(user));
    when(createLogHandler.createLog(any(), any(), any())).thenThrow(new IllegalStateException(
        "bad value 'x\r\n2026-01-01 INFO forged'", new IllegalArgumentException("cause\nINFO forged too")));

    Logger logger = (Logger) LoggerFactory.getLogger(LogAsyncController.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      logAsyncController.createLog(TEST_PROJECT_KEY, createLogRqPart, httpServletRequest, user);
    } finally {
      logger.detachAppender(appender);
    }

    assertEquals(1, appender.list.size());
    ILoggingEvent event = appender.list.get(0);
    assertNull(event.getThrowableProxy());
    String logged = event.getFormattedMessage();
    assertFalse(logged.contains("\r") || logged.contains("\n"));
    assertTrue(logged.contains("x\\r\\n2026-01-01 INFO forged"));
    assertTrue(logged.contains("cause\\nINFO forged too"));
  }
}
