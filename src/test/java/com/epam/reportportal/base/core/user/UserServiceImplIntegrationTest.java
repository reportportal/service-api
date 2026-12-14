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

import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.ws.BaseMvcTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;

/**
 * {@link UserService#findByIdForUpdate} against the database: a user already held by the request (as the owner
 * permission check holds it) comes back with the committed row, not with the values read before the lock.
 */
@Sql({"/db/fill/user/user-fill.sql"})
class UserServiceImplIntegrationTest extends BaseMvcTest {

  @Autowired
  private UserService userService;

  @Autowired
  private UserRepository userRepository;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Test
  void findByIdForUpdateRefreshesAUserLoadedBeforeTheLock() {
    var stale = userRepository.findByLogin("han_solo").orElseThrow();
    var id = stale.getId();
    jdbcTemplate.update("UPDATE users SET login = ?, email = ?, full_name = ? WHERE id = ?",
        "han_solo_new@domain.com", "han_solo_new@domain.com", "Committed Name", id);

    var locked = userService.findByIdForUpdate(id);

    assertSame(stale, locked);
    assertEquals("han_solo_new@domain.com", locked.getLogin());
    assertEquals("han_solo_new@domain.com", locked.getEmail());
    assertEquals("Committed Name", locked.getFullName());
  }
}
