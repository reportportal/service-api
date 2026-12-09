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

package com.epam.reportportal.base.core.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

  @Mock
  private UserRepository userRepository;

  @InjectMocks
  private UserServiceImpl userService;

  @Test
  void findByIdForUpdateLocksTheRowBeforeReadingTheUser() {
    var user = new User();
    user.setId(2L);
    when(userRepository.findIdByIdForUpdate(2L)).thenReturn(Optional.of(2L));
    when(userRepository.findById(2L)).thenReturn(Optional.of(user));

    assertSame(user, userService.findByIdForUpdate(2L));

    var order = inOrder(userRepository);
    order.verify(userRepository).findIdByIdForUpdate(2L);
    order.verify(userRepository).findById(2L);
    order.verify(userRepository).refresh(user);
  }

  @Test
  void findByIdForUpdateOfMissingUserThrowsUserNotFound() {
    when(userRepository.findById(4L)).thenReturn(Optional.empty());

    var ex = assertThrows(ReportPortalException.class, () -> userService.findByIdForUpdate(4L));

    assertEquals(ErrorType.USER_NOT_FOUND, ex.getErrorType());
  }
}
