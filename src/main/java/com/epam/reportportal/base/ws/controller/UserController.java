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

package com.epam.reportportal.base.ws.controller;

import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_EDIT_USER;
import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_OWNER;
import static com.epam.reportportal.base.auth.permissions.Permissions.IS_ADMIN;
import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.OK;

import com.epam.reportportal.base.core.integration.grafana.GrafanaSessionCookieIssuer;
import com.epam.reportportal.base.core.launch.util.LinkGenerator;
import com.epam.reportportal.base.core.user.ApiKeyHandler;
import com.epam.reportportal.base.core.user.CreateUserHandler;
import com.epam.reportportal.base.core.user.DeleteUserHandler;
import com.epam.reportportal.base.core.user.EditUserHandler;
import com.epam.reportportal.base.core.user.GetUserHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.EntityUtils;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.CompositeFilter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Queryable;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.model.ApiKeyRQ;
import com.epam.reportportal.base.model.ApiKeyRS;
import com.epam.reportportal.base.model.ApiKeysRS;
import com.epam.reportportal.base.model.DeleteBulkRS;
import com.epam.reportportal.base.model.ModelViews;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.model.YesNoRS;
import com.epam.reportportal.base.model.user.ChangePasswordRQ;
import com.epam.reportportal.base.model.user.EditUserRQ;
import com.epam.reportportal.base.model.user.ResetPasswordRQ;
import com.epam.reportportal.base.model.user.RestorePasswordRQ;
import com.epam.reportportal.base.model.user.UserResource;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import com.epam.reportportal.base.ws.resolver.ActiveRole;
import com.epam.reportportal.base.ws.resolver.FilterFor;
import com.epam.reportportal.base.ws.resolver.ResponseView;
import com.epam.reportportal.base.ws.resolver.SortFor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.jooq.Operator;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/users")
@RequiredArgsConstructor
@Tag(name = "Users", description = "User Controller")
public class UserController {

  private final CreateUserHandler createUserMessageHandler;

  private final EditUserHandler editUserMessageHandler;

  private final DeleteUserHandler deleteUserHandler;

  private final ApiKeyHandler apiKeyHandler;

  private final GetUserHandler getUserHandler;

  private final LinkGenerator linkGenerator;
  private final GrafanaSessionCookieIssuer grafanaSessionCookieIssuer;

  @DeleteMapping(value = "/{id}")
  @Operation(summary = "Delete specified user")
  public OperationCompletionRS deleteUser(@PathVariable(value = "id") Long userId,
      @AuthenticationPrincipal ReportPortalUser currentUser) {
    return deleteUserHandler.deleteUser(userId, currentUser);
  }

  @DeleteMapping
  @PreAuthorize(IS_ADMIN)
  @ResponseStatus(OK)
  @Operation(summary = "Delete specified users by ids")
  public DeleteBulkRS deleteUsers(@RequestParam(value = "ids") List<Long> ids,
      @AuthenticationPrincipal ReportPortalUser user) {
    return deleteUserHandler.deleteUsers(ids, user);
  }

  @Transactional
  @PutMapping(value = "/{login}")
  @PreAuthorize(ALLOWED_TO_EDIT_USER)
  @Operation(summary = "Edit specified user", description = "Only for administrators and profile's owner")
  public OperationCompletionRS editUser(@PathVariable String login,
      @RequestBody @Validated EditUserRQ editUserRQ, @ActiveRole UserRole role,
      @AuthenticationPrincipal ReportPortalUser currentUser) {
    return editUserMessageHandler.editUser(EntityUtils.normalizeId(login), editUserRQ, currentUser);
  }

  @Transactional(readOnly = true)
  @GetMapping(value = "/{login}")
  @ResponseView(ModelViews.FullUserView.class)
  @PreAuthorize(ALLOWED_TO_EDIT_USER)
  @Operation(summary = "Return information about specified user", description = "Only for administrators and profile's owner")
  public UserResource getUser(@PathVariable String login,
      @AuthenticationPrincipal ReportPortalUser currentUser) {
    return getUserHandler.getUser(EntityUtils.normalizeId(login), currentUser);
  }

  @Transactional
  @GetMapping(value = {"", "/"})
  @Operation(summary = "Return information about current logged-in user")
  public UserResource getMyself(@AuthenticationPrincipal ReportPortalUser reportPortalUser, HttpServletRequest request,
      HttpServletResponse response) {
    grafanaSessionCookieIssuer.issue(reportPortalUser, request, response);
    return getUserHandler.getUser(reportPortalUser);
  }

  @Transactional(readOnly = true)
  @GetMapping(value = "/all")
  @ResponseView(ModelViews.FullUserView.class)
  @PreAuthorize(IS_ADMIN)
  @Operation(summary = "Return information about all users", description = "Allowable only for users with administrator role")
  public Page<UserResource> getUsers(@FilterFor(User.class) Filter filter,
      @SortFor(User.class) Pageable pageable, @FilterFor(User.class) Queryable queryable,
      @AuthenticationPrincipal ReportPortalUser currentUser) {
    return getUserHandler.getAllUsers(new CompositeFilter(Operator.AND, filter, queryable),
        pageable
    );
  }


  @Transactional
  @PostMapping(value = "/password/restore")
  @ResponseStatus(OK)
  @Operation(summary = "Create a restore password request")
  public OperationCompletionRS restorePassword(@RequestBody @Validated RestorePasswordRQ rq) {
    return createUserMessageHandler.createRestorePasswordBid(rq, linkGenerator.configuredUiBaseUrl().orElse(null));
  }

  @Transactional
  @PostMapping(value = "/password/reset")
  @ResponseStatus(OK)
  @Operation(summary = "Reset password")
  public OperationCompletionRS resetPassword(@RequestBody @Validated ResetPasswordRQ rq) {
    return createUserMessageHandler.resetPassword(rq);
  }

  @Transactional(readOnly = true)
  @GetMapping(value = "/password/reset/{uuid}")
  @ResponseStatus(OK)
  @Operation(summary = "Check if a restore password bid exists")
  public YesNoRS isRestorePasswordBidExist(@PathVariable String uuid) {
    return createUserMessageHandler.isResetPasswordBidExist(uuid);
  }

  @Transactional
  @PostMapping(value = "/password/change")
  @ResponseStatus(OK)
  @Operation(summary = "Change own password")
  public OperationCompletionRS changePassword(
      @RequestBody @Validated ChangePasswordRQ changePasswordRQ,
      @AuthenticationPrincipal ReportPortalUser currentUser) {
    return editUserMessageHandler.changePassword(currentUser, changePasswordRQ);
  }

  @Transactional(readOnly = true)
  @GetMapping(value = "/{userName}/projects")
  @ResponseStatus(OK)
  public Map<String, UserResource.AssignedProject> getUserProjects(@PathVariable String userName,
      @AuthenticationPrincipal ReportPortalUser currentUser) {
    return getUserHandler.getUserProjects(userName, currentUser);
  }

  @Transactional(readOnly = true)
  @GetMapping(value = "/search")
  @ResponseStatus(OK)
  @PreAuthorize(IS_ADMIN)
  public Iterable<UserResource> findUsers(@RequestParam(value = "term") String term,
      Pageable pageable, @AuthenticationPrincipal ReportPortalUser user) {
    return getUserHandler.searchUsers(term, pageable);
  }

  @PostMapping(value = "/{userId}/api-keys")
  @ResponseStatus(CREATED)
  @Operation(summary = "Create new Api Key for current user")
  public ApiKeyRS createApiKey(@RequestBody @Validated ApiKeyRQ apiKeyRQ,
      @AuthenticationPrincipal ReportPortalUser currentUser, @PathVariable Long userId) {
    return apiKeyHandler.createApiKey(apiKeyRQ.getName(), currentUser);
  }

  @DeleteMapping(value = "/{userId}/api-keys/{keyId}")
  @ResponseStatus(OK)
  @Operation(summary = "Delete specified Api Key")
  @PreAuthorize(ALLOWED_TO_OWNER)
  public OperationCompletionRS deleteApiKey(@PathVariable Long keyId, @PathVariable Long userId,
      @AuthenticationPrincipal ReportPortalUser currentUser) {
    return apiKeyHandler.deleteApiKey(keyId, userId, currentUser);
  }

  @GetMapping(value = "/api-keys")
  @ResponseStatus(OK)
  @Operation(summary = "Get List of users Api Keys")
  public ApiKeysRS getUsersApiKeys(@AuthenticationPrincipal ReportPortalUser currentUser) {
    return apiKeyHandler.getAllUsersApiKeys(currentUser.getUserId());
  }

}
