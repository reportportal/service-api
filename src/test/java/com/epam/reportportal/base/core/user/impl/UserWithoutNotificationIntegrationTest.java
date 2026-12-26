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

package com.epam.reportportal.base.core.user.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

import com.epam.reportportal.api.model.InstanceRole;
import com.epam.reportportal.api.model.NewUserRequest;
import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.events.domain.UserCreatedEvent;
import com.epam.reportportal.base.core.events.domain.UserDeletedEvent;
import com.epam.reportportal.base.core.user.CreateUserHandler;
import com.epam.reportportal.base.core.user.DeleteUserHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.ws.BaseMvcTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;

/**
 * The user paths without notification create and delete like the normal ones, publish the same activity events, and
 * touch no mail service.
 */
class UserWithoutNotificationIntegrationTest extends BaseMvcTest {

  @Autowired
  private CreateUserHandler createUserHandler;

  @Autowired
  private DeleteUserHandler deleteUserHandler;

  @Autowired
  private UserRepository userRepository;

  @Autowired
  private ApplicationEvents applicationEvents;

  @Test
  void createAndDeleteWithoutMail() {
    ReportPortalUser admin = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR,
        OrganizationRole.MANAGER, ProjectRole.EDITOR, 1L);
    Long id = createUserHandler.createUserWithoutNotification(new NewUserRequest("no.mail@example.com", "No Mail",
        InstanceRole.USER, NewUserRequest.AccountTypeEnum.INTERNAL, "test:no-mail", null, true), admin).getId();

    assertThat(userRepository.findById(id)).hasValueSatisfying(u -> {
      assertThat(u.getEmail()).isEqualTo("no.mail@example.com");
      assertThat(u.getExternalId()).isEqualTo("test:no-mail");
      assertThat(u.getPassword()).isNull();
    });
    assertThat(applicationEvents.stream(UserCreatedEvent.class)).hasSize(1);

    deleteUserHandler.deleteUserWithoutNotification(id, admin);

    assertThat(userRepository.findById(id)).isEmpty();
    assertThat(applicationEvents.stream(UserDeletedEvent.class)).hasSize(1);
    verifyNoInteractions(mailServiceFactory);
  }
}
