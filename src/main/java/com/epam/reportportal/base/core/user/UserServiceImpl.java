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

import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.USER_NOT_FOUND;

import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Default implementation of {@link UserService} that provides user retrieval operations by {@link UserRepository}.
 *
 * <p>When a user with the requested id cannot be found, methods of this implementation throw a
 * {@link ReportPortalException} with the {@code USER_NOT_FOUND} error type.
 *
 * @author <a href="mailto:siarhei_hrabko@epam.com">Siarhei Hrabko</a>
 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

  private final UserRepository userRepository;

  @Override
  public User findById(Long userId) {
    return userRepository.findById(userId)
        .orElseThrow(() -> new ReportPortalException(USER_NOT_FOUND,
            Suppliers.formattedSupplier("User with id '{}' not found", userId).get()));
  }

  @Override
  public User findByIdForUpdate(Long userId) {
    userRepository.findIdByIdForUpdate(userId);
    var user = findById(userId);
    // The request may already hold this user (the owner permission check loads it before the handler), and findById
    // returns that copy as it was read before the lock. Refresh it so the caller works on the committed row.
    userRepository.refresh(user);
    return user;
  }
}
