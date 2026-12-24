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

import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JStaleMaterializedView.STALE_MATERIALIZED_VIEW;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.api.model.FilterOperation;
import com.epam.reportportal.api.model.SearchCriteriaRQ;
import com.epam.reportportal.api.model.SearchCriteriaSearchCriteriaInner;
import com.epam.reportportal.base.core.user.ApiKeyHandler;
import com.epam.reportportal.base.infrastructure.model.ValidationConstraints;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.WidgetRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.OrganizationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.widget.Widget;
import com.epam.reportportal.base.infrastructure.persistence.entity.widget.WidgetType;
import com.epam.reportportal.base.model.ApiKeyRQ;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.model.user.ChangePasswordRQ;
import com.epam.reportportal.base.model.user.EditUserRQ;
import com.epam.reportportal.base.model.user.ResetPasswordRQ;
import com.epam.reportportal.base.model.user.RestorePasswordRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.List;
import org.apache.commons.lang3.RandomStringUtils;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.json.JsonMapper;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@Sql("/db/user/user-fill.sql")
class UserControllerTest extends BaseMvcTest {

  private static final String USER_PERSONAL_URL = "/v1/users";
  private static final String USERS_URL = "/v1/users/";
  private static final String NEW_USERS_URL = "/users/";
  private static final String DEFAULT_USERNAME = "default@reportportal.internal";
  @Autowired
  ApiKeyHandler apiKeyHandler;
  @Autowired
  private JsonMapper objectMapper;
  @Autowired
  private UserRepository userRepository;
  @Autowired
  private com.epam.reportportal.base.auth.userdetails.DefaultUserDetailsService userDetailsService;
  @Autowired
  @org.springframework.beans.factory.annotation.Qualifier("caffeineCacheManager")
  private org.springframework.cache.CacheManager cacheManager;

  @Autowired
  private WidgetRepository widgetRepository;
  @Autowired
  private OrganizationRepository organizationRepository;
  @Autowired
  private ProjectRepository projectRepository;
  @Autowired
  private DSLContext dsl;

  @org.junit.jupiter.api.AfterEach
  void clearUserAuthDataCache() {
    // the test transaction is rolled back but the cache is not: do not leak entries into other tests
    cacheManager.getCache("userAuthDataCache").clear();
  }

  @Test
  void deleteUserNegative() throws Exception {
    /* Administrator cannot remove him/her-self */
    mockMvc.perform(delete(USERS_URL + "1").with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isForbidden());
  }

  @Test
  void deleteUserPositive() throws Exception {
    mockMvc.perform(delete(USERS_URL + "2").with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
  }

  @Test
  @Sql({"/db/user/user-fill.sql", "/db/user/user-personal-project-widget.sql"})
  void deleteUserWithRenderingWidgetInPersonalProject() throws Exception {
    String login = userRepository.findById(2L).orElseThrow().getLogin();
    List<String> healthCheck = List.of(WidgetType.COMPONENT_HEALTH_CHECK_TABLE.getType());
    // the widget is reached both through its owner and through the personal project, so its view is
    // registered as stale twice in the deletion transaction
    assertEquals(List.of(100L), widgetRepository.findAllByOwnerAndWidgetTypeIn(login, healthCheck)
        .stream().map(Widget::getId).toList());
    assertEquals(List.of(100L), widgetRepository.findAllByProjectIdAndWidgetTypeIn(100L, healthCheck)
        .stream().map(Widget::getId).toList());
    assertEquals(100L, organizationRepository.findByOwnerIdAndOrganizationType(2L,
        OrganizationType.PERSONAL).orElseThrow().getId());

    mockMvc.perform(delete(USERS_URL + "2").with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    Assertions.assertTrue(userRepository.findById(2L).isEmpty());
    Assertions.assertTrue(projectRepository.findById(100L).isEmpty());
    assertEquals(List.of("widget_100_100"), dsl.select(STALE_MATERIALIZED_VIEW.NAME)
        .from(STALE_MATERIALIZED_VIEW)
        .fetch(STALE_MATERIALIZED_VIEW.NAME));
  }

  @Test
  void deleteUsers() throws Exception {
    mockMvc.perform(delete(USER_PERSONAL_URL).with(token(oAuthHelper.getSuperadminToken()))
            .contentType(APPLICATION_JSON)
            .param("ids", "1", "2"))
        .andExpect(status().isOk());
  }

  @Test
  void editUserPositive() throws Exception {
    EditUserRQ rq = new EditUserRQ();
    rq.setFullName("Vasya Pupkin");
    rq.setEmail("defaultemail@domain.com");
    rq.setRole("USER");
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getSuperadminToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(rq))).andExpect(status().isOk());
  }

  @Test
  void editUserShortName() throws Exception {
    EditUserRQ editUserRQ = new EditUserRQ();
    editUserRQ.setEmail("defaltemail@domain.com");
    editUserRQ.setFullName("1");
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getSuperadminToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(editUserRQ))).andExpect(status().isBadRequest());
  }

  @Test
  void editUserLongName() throws Exception {
    EditUserRQ editUserRQ = new EditUserRQ();
    editUserRQ.setEmail("defaltemail@domain.com");
    editUserRQ.setFullName(RandomStringUtils.insecure().nextAlphabetic(257));
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getSuperadminToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(editUserRQ))).andExpect(status().isBadRequest());
  }

  @Test
  void editUserNotUniqueEmail() throws Exception {
    EditUserRQ editUserRQ = new EditUserRQ();
    editUserRQ.setFullName("Vasya Pupkin");
    editUserRQ.setEmail("admin@reportportal.internal");
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getSuperadminToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(editUserRQ))).andExpect(status().is(409));
  }

  @Test
  void editUserUniqueEmail() throws Exception {
    EditUserRQ editUserRQ = new EditUserRQ();
    editUserRQ.setFullName("Vasya Pupkin");
    editUserRQ.setEmail("user1uniquemail@epam.com");
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getSuperadminToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(editUserRQ))).andExpect(status().isOk());
  }

  @Test
  void editAccountTypeByAdmin() throws Exception {
    EditUserRQ editUserRQ = new EditUserRQ();
    editUserRQ.setAccountType("INTERNAL");
    editUserRQ.setEmail("user1uniquemail@epam.com");
    editUserRQ.setFullName("randName");
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getSuperadminToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(editUserRQ))).andExpect(status().isOk());
  }

  @Test
  void editAccountTypeByAdminNegative() throws Exception {
    EditUserRQ editUserRQ = new EditUserRQ();
    editUserRQ.setAccountType("GITHUB");
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getSuperadminToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(editUserRQ))).andExpect(status().isBadRequest());
  }

  @Test
  void editActiveByAdmin() throws Exception {
    EditUserRQ editUserRQ = new EditUserRQ();
    editUserRQ.setActive(false);
    editUserRQ.setEmail("user1uniquemail@epam.com");
    editUserRQ.setFullName("randName");
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getSuperadminToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(editUserRQ))).andExpect(status().isOk());
  }

  @Test
  void editAccountTypeByNotAdmin() throws Exception {
    EditUserRQ editUserRQ = new EditUserRQ();
    editUserRQ.setAccountType("INTERNAL");
    editUserRQ.setEmail("user1uniquemail@epam.com");
    editUserRQ.setFullName("randName");
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getDefaultToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(editUserRQ))).andExpect(status().isForbidden());
  }

  @Test
  void editActiveByNotAdmin() throws Exception {
    EditUserRQ editUserRQ = new EditUserRQ();
    editUserRQ.setActive(false);
    editUserRQ.setEmail("user1uniquemail@epam.com");
    editUserRQ.setFullName("randName");
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getDefaultToken()))
            .contentType(APPLICATION_JSON)
            .content(objectMapper.writeValueAsBytes(editUserRQ)))
        .andExpect(status().isForbidden());
  }

  @Test
  void editExternalIdByNotAdmin() throws Exception {
    EditUserRQ editUserRQ = new EditUserRQ();
    editUserRQ.setExternalId("test");
    editUserRQ.setEmail("user1uniquemail@epam.com");
    editUserRQ.setFullName("randName");
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getDefaultToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(editUserRQ))).andExpect(status().isForbidden());
  }

  @Test
  void getUserPositive() throws Exception {
    mockMvc.perform(get(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
  }

  @Test
  void getUserPositiveUsingApiToken() throws Exception {
    var apikeyRs = apiKeyHandler.createApiKey("test",
        getRpUser("superadmin", UserRole.ADMINISTRATOR, OrganizationRole.MEMBER, ProjectRole.EDITOR, 1L));

    mockMvc.perform(get(USERS_URL + DEFAULT_USERNAME).with(
            token(apikeyRs.getApiKey())))
        .andExpect(status().isOk());
  }

  @Test
  void getUsersPositive() throws Exception {
    mockMvc.perform(get(USERS_URL + "all").with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
  }


  @Test
  void changePasswordWrongOldPassword() throws Exception {
    ChangePasswordRQ rq = new ChangePasswordRQ();
    rq.setOldPassword("password");
    rq.setNewPassword("12345");
    mockMvc.perform(post(USERS_URL + "password/change").with(token(oAuthHelper.getDefaultToken()))
        .content(objectMapper.writeValueAsBytes(rq))
        .contentType(APPLICATION_JSON)).andExpect(status().isBadRequest());
  }

  @Test
  void changePasswordPositive() throws Exception {
    ChangePasswordRQ rq = new ChangePasswordRQ();
    rq.setOldPassword("1q2w3e");
    rq.setNewPassword("newPassword%123");

    when(mailServiceFactory.getDefaultEmailService(true)).thenReturn(emailService);
    doNothing().when(emailService).sendChangePasswordConfirmation(any(), any(), any());

    mockMvc.perform(post(USERS_URL + "password/change").with(token(oAuthHelper.getDefaultToken()))
        .content(objectMapper.writeValueAsBytes(rq))
        .contentType(APPLICATION_JSON)).andExpect(status().isOk());
  }

  @Test
  void changePasswordLongNewPassword() throws Exception {
    ChangePasswordRQ rq = new ChangePasswordRQ();
    rq.setOldPassword("1q2w3e");
    rq.setNewPassword(
        RandomStringUtils.insecure().nextAlphabetic(ValidationConstraints.MAX_PASSWORD_LENGTH + 1));
    mockMvc.perform(post(USERS_URL + "password/change").with(token(oAuthHelper.getDefaultToken()))
        .content(objectMapper.writeValueAsBytes(rq))
        .contentType(APPLICATION_JSON)).andExpect(status().isBadRequest());
  }

  @Test
  void changePasswordShortNewPassword() throws Exception {
    ChangePasswordRQ rq = new ChangePasswordRQ();
    rq.setOldPassword("1q2w3e");
    rq.setNewPassword(
        RandomStringUtils.insecure().nextAlphabetic(ValidationConstraints.MIN_PASSWORD_LENGTH - 1));
    mockMvc.perform(post(USERS_URL + "password/change").with(token(oAuthHelper.getDefaultToken()))
        .content(objectMapper.writeValueAsBytes(rq))
        .contentType(APPLICATION_JSON)).andExpect(status().isBadRequest());
  }

  @Test
  void restorePassword() throws Exception {
    final RestorePasswordRQ restorePasswordRQ = new RestorePasswordRQ();
    restorePasswordRQ.setEmail("default@reportportal.internal");

    when(mailServiceFactory.getDefaultEmailService(true)).thenReturn(emailService);
    doNothing().when(emailService).sendRestorePasswordEmail(any(), any(), any(), any());

    mockMvc.perform(post(USERS_URL + "password/restore").with(token(oAuthHelper.getDefaultToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(restorePasswordRQ))).andExpect(status().isOk());
  }

  @Test
  void resetPassword() throws Exception {
    final ResetPasswordRQ resetPasswordRQ = new ResetPasswordRQ();
    resetPasswordRQ.setPassword("Password%123");
    resetPasswordRQ.setUuid("e5f98deb-8966-4b2d-ba2f-35bc69d30c06");
    mockMvc.perform(post(USERS_URL + "password/reset").with(token(oAuthHelper.getDefaultToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(resetPasswordRQ))).andExpect(status().isOk());
  }

  @Test
  void isRestorePasswordBidExist() throws Exception {
    mockMvc.perform(get(USERS_URL + "password/reset/e5f98deb-8966-4b2d-ba2f-35bc69d30c06").with(
            token(oAuthHelper.getDefaultToken()))
        .contentType(APPLICATION_JSON)).andExpect(status().isOk());
  }

  @Test
  void ownEmailChangeByNonAdministratorIsForbidden() throws Exception {
    final String newEmail = "default-new@reportportal.internal";
    EditUserRQ rq = new EditUserRQ();
    rq.setFullName("Renamed Default");
    rq.setEmail(newEmail);
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getDefaultToken()))
            .contentType(APPLICATION_JSON)
            .content(objectMapper.writeValueAsBytes(rq)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.message").value(containsString("Only an administrator can change the email")));

    var user = userRepository.findByLogin(DEFAULT_USERNAME).orElseThrow();
    assertEquals(DEFAULT_USERNAME, user.getEmail());
    Assertions.assertTrue(userRepository.findByEmail(newEmail).isEmpty());
  }

  @Test
  void ownProfileEditWithUnchangedEmailByNonAdministratorIsAllowed() throws Exception {
    EditUserRQ rq = new EditUserRQ();
    rq.setFullName("Renamed Default");
    rq.setEmail(DEFAULT_USERNAME);
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getDefaultToken()))
            .contentType(APPLICATION_JSON)
            .content(objectMapper.writeValueAsBytes(rq)))
        .andExpect(status().isOk());

    assertEquals("Renamed Default", userRepository.findByLogin(DEFAULT_USERNAME).orElseThrow().getFullName());
  }

  @Test
  void emailChangeByAdministratorIsAppliedAndOldLoginIsNotServedFromCache() throws Exception {
    final String newEmail = "default-new@reportportal.internal";
    // password login resolves the account through this (cached, keyed by login) lookup: prime the cache for the old
    // login, as a login attempt right before the change would
    Assertions.assertEquals(DEFAULT_USERNAME, userDetailsService.loadUserByUsername(DEFAULT_USERNAME).getUsername());

    EditUserRQ rq = new EditUserRQ();
    rq.setEmail(newEmail);
    mockMvc.perform(put(USERS_URL + DEFAULT_USERNAME).with(token(oAuthHelper.getSuperadminToken()))
            .contentType(APPLICATION_JSON)
            .content(objectMapper.writeValueAsBytes(rq)))
        .andExpect(status().isOk());

    var changed = userRepository.findByEmail(newEmail).orElseThrow();
    assertEquals(newEmail, changed.getLogin());
    Assertions.assertThrows(org.springframework.security.core.userdetails.UsernameNotFoundException.class,
        () -> userDetailsService.loadUserByUsername(DEFAULT_USERNAME));
    Assertions.assertEquals(newEmail, userDetailsService.loadUserByUsername(newEmail).getUsername());
  }

  @Test
  void getUserProjects() throws Exception {
    mockMvc.perform(get(USERS_URL + DEFAULT_USERNAME + "/projects").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());
  }

  @Test
  @Sql("/db/user/user-viewer.sql")
  void getUserProjectsOfAnotherUserIsForbidden() throws Exception {
    String otherUserToken = oAuthHelper.createAccessToken("customeremail@domain.com", "1q2w3e", UserRole.USER);
    mockMvc.perform(get(USERS_URL + DEFAULT_USERNAME + "/projects").with(token(otherUserToken)))
        .andExpect(status().isForbidden());
  }

  @Test
  @Sql("/db/user/user-viewer.sql")
  void getUserProjectsOfAnotherUserByAdministrator() throws Exception {
    mockMvc.perform(get(USERS_URL + "customeremail@domain.com/projects").with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
  }

  @Test
  void getMyself() throws Exception {
    mockMvc.perform(get(USERS_URL).with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());
  }

  @Test
  void findUsers() throws Exception {
    MvcResult mvcResult = mockMvc.perform(
            get(USERS_URL + "search?term=e").with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();
    var userResources = objectMapper.readValue(mvcResult.getResponse().getContentAsString(), Page.class);

    Assertions.assertNotNull(userResources);
    assertEquals(2, userResources.getContent().size());
  }

  @Test
  void userPhoto() throws Exception {
    var requestBuilder = MockMvcRequestBuilders.multipart(
            "/users/2/avatar")
        .file(new MockMultipartFile("file", "file", "image/png",
            new ClassPathResource("image/image.png").getInputStream()))
        .contentType(MediaType.MULTIPART_FORM_DATA);

    mockMvc.perform(requestBuilder.with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isCreated());

    mockMvc.perform(get("/users/2/avatar?thumbnail=false")
            .with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());

    mockMvc.perform(get("/users/2/avatar?thumbnail=true").with(
            token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());

    mockMvc.perform(delete("/users/2/avatar").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isNoContent());

    mockMvc.perform(get("/users/2/avatar?thumbnail=false")
            .with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isNotFound());

    mockMvc.perform(get("/users/2/avatar?thumbnail=true")
            .with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isNotFound());
  }

  @ParameterizedTest
  @ValueSource(strings = {"image/png", "image/*"})
  void missingUserPhotoWithImageAcceptHeader(String accept) throws Exception {
    mockMvc.perform(get("/users/2/avatar")
            .header("Accept", accept)
            .with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isNotFound());
  }

  @ParameterizedTest
  @CsvSource(value = {
      "abcABC123",
      "abcABC123-",
      "abcABC123.",
      "abcABC123_",
      "abcABC123~",
      "abcABC123+",
      "abcABC123/"
  }, delimiter = '|')
  void createApiKey(String name) throws Exception {
    var apiKeyRq = new ApiKeyRQ();
    apiKeyRq.setName(name);
    mockMvc.perform(post("/v1/users/1/api-keys")
        .with(token(oAuthHelper.getSuperadminToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(apiKeyRq))).andExpect(status().isCreated());
  }

  @ParameterizedTest
  @CsvSource(value = {
      "abcABC123,",
      "abcABC123!",
      "abcABC123{",
      "abcABC123-._~+/,!{}",
      "abcABC123=",
      "abcABC 123"
  }, delimiter = '|')
  void createApiKeyWrongPattern(String name) throws Exception {
    var apiKeyRq = new ApiKeyRQ();
    apiKeyRq.setName(name);
    mockMvc.perform(post("/v1/users/1/api-keys")
        .with(token(oAuthHelper.getDefaultToken()))
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(apiKeyRq))).andExpect(status().is4xxClientError());
  }


  @ParameterizedTest
  @CsvSource(value = {
      "uuid|NE|9a1e9d3d-3587-4bce-9cff-36db5eecb439|2",
      "external_id|EQ|9a1e9d3d-3587-4bce-9cff-36db5eecb439|0",
      "email|CNT|admin@reportportal.internal|1",
      "full_name|CNT|ter|2",
      "account_type|EQ|INTERNAL|2",
      "instance_role|EQ|USER|1",
      "active|EQ|true|2",
      "active|EQ|false|0",
      "created_at|GT|2025-05-05T13:26:48.856881Z|2",
      "updated_at|GT|2025-05-05T13:26:48.856881Z|2",
      "org_id|EQ|1|2",
      "org_id|EQ|2|0"
  }, delimiter = '|')
  void getInstanceUsersPositive(String field, String op, String value, int expCount)
      throws Exception {
    SearchCriteriaSearchCriteriaInner inner = new SearchCriteriaSearchCriteriaInner()
        .filterKey(field)
        .operation(FilterOperation.fromValue(op))
        .value(value);

    var criteria = new SearchCriteriaRQ().addSearchCriteriaItem(inner);

    mockMvc.perform(post(NEW_USERS_URL + "searches")
            .with(token(oAuthHelper.getSuperadminToken()))
            .contentType(APPLICATION_JSON)
            .content(objectMapper.writeValueAsBytes(criteria)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total_count").value(expCount));
  }

  @Test
  void searchInstanceUsersPositiveEmptyRequest() throws Exception {
    mockMvc.perform(post(NEW_USERS_URL + "searches")
            .with(token(oAuthHelper.getSuperadminToken()))
            .contentType(APPLICATION_JSON)
            .content("{}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total_count").value(2));
  }
}
