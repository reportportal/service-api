/*
 * Copyright 2025 EPAM Systems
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

package com.epam.reportportal.base.auth.userdetails;

import static com.epam.reportportal.base.core.configs.security.converters.UserReportPortalUserConverter.TO_REPORT_PORTAL_USER;

import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Spring's {@link UserDetailsService} implementation for external users. Uses {@link User} entity from ReportPortal
 * database.
 *
 * @author <a href="mailto:reingold_shekhtel@epam.com">Reingold Shekhtel</a>
 */
@Service
public class ExternalUserDetailsService implements UserDetailsService {

  private UserRepository userRepository;

  @Autowired
  public void setUserRepository(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  /**
   * Loads user by external ID.
   *
   * <p>No transaction here: the lookup is one cached statement, and a transaction would take a connection from the pool
   * on a cache hit too.
   *
   * @param externalId the external ID to search for
   * @return UserDetails object containing user information
   * @throws UsernameNotFoundException if the user is not found
   */
  @Override
  public UserDetails loadUserByUsername(String externalId) throws UsernameNotFoundException {
    return userRepository.findAuthDataByExternalId(externalId)
        .map(TO_REPORT_PORTAL_USER)
        .orElseThrow(() -> new UsernameNotFoundException("User not found"));
  }
}
