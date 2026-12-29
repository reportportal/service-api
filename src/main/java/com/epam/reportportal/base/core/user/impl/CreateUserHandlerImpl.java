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

package com.epam.reportportal.base.core.user.impl;

import static com.epam.reportportal.base.infrastructure.persistence.commons.Predicates.equalTo;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.fail;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.ACCESS_DENIED;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.RESOURCE_ALREADY_EXISTS;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.USER_NOT_FOUND;
import static com.epam.reportportal.base.util.email.EmailRulesValidator.NORMALIZE_EMAIL;
import static com.epam.reportportal.base.ws.converter.converters.UserConverter.TO_ACTIVITY_RESOURCE;
import static java.util.Optional.ofNullable;

import com.epam.reportportal.api.model.InstanceUser;
import com.epam.reportportal.api.model.NewUserRequest;
import com.epam.reportportal.base.core.events.domain.UserCreatedEvent;
import com.epam.reportportal.base.core.user.CreateUserHandler;
import com.epam.reportportal.base.core.user.PasswordPolicyService;
import com.epam.reportportal.base.core.user.UserMutationService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.RestorePasswordBidRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.RestorePasswordBid;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.YesNoRS;
import com.epam.reportportal.base.model.user.ResetPasswordRQ;
import com.epam.reportportal.base.model.user.RestorePasswordRQ;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import com.epam.reportportal.base.util.email.MailServiceFactory;
import com.epam.reportportal.base.ws.converter.builders.UserBuilder;
import com.epam.reportportal.base.ws.converter.converters.RestorePasswordBidConverter;
import com.epam.reportportal.base.ws.converter.converters.UserConverter;
import jakarta.persistence.PersistenceException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Implementation of Create User handler.
 *
 * @author Andrei_Ramanchuk
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CreateUserHandlerImpl implements CreateUserHandler {

  public static final String BID_TYPE = "type";
  public static final String INTERNAL_BID_TYPE = "internal";
  public static final String EMAIL_HAS_BEEN_SENT = "Your request has been processed. The letter will be sent to the address if it is registered in the system.";

  private final UserRepository userRepository;
  private final MailServiceFactory emailServiceFactory;
  private final RestorePasswordBidRepository restorePasswordBidRepository;
  private final ThreadPoolTaskExecutor emailExecutorService;
  private final PasswordEncoder passwordEncoder;
  private final ApplicationEventPublisher eventPublisher;
  private final UserMutationService userMutationService;
  private final PasswordPolicyService passwordPolicyService;

  // Kept in sync with rp.environment.variable.clean.restorePasswordBid.retentionPeriod (service-jobs).
  @Value("${rp.restore.password.bid.ttl:PT24H}")
  private Duration restorePasswordBidTtl;

  @Value("${rp.restore.password.cooldown:PT60S}")
  private Duration restorePasswordCooldown;

  @Override
  public InstanceUser createUser(NewUserRequest request, ReportPortalUser creator,
      String basicUrl) {
    var email = userMutationService.normalizeAndValidateEmail(request.getEmail());
    request.setEmail(email);
    ofNullable(request.getPassword()).ifPresent(passwordPolicyService::validate);

    var savedUser = saveUser(request);

    var userCreatedEvent = new UserCreatedEvent(
        TO_ACTIVITY_RESOURCE.apply(savedUser, null),
        creator.getUserId(),
        creator.getEmail()
    );
    eventPublisher.publishEvent(userCreatedEvent);

    emailExecutorService.execute(() -> emailServiceFactory.getDefaultEmailService(true)
        .sendCreateUserConfirmationEmail(request, basicUrl));

    return UserConverter.TO_INSTANCE_USER.apply(savedUser);
  }

  @Override
  public InstanceUser createUserWithoutNotification(NewUserRequest request, ReportPortalUser creator) {
    var email = userMutationService.normalizeAndValidateEmail(request.getEmail());
    request.setEmail(email);
    ofNullable(request.getPassword()).ifPresent(passwordPolicyService::validate);

    var savedUser = saveUser(request);
    eventPublisher.publishEvent(new UserCreatedEvent(TO_ACTIVITY_RESOURCE.apply(savedUser, null),
        creator.getUserId(), creator.getEmail()));
    return UserConverter.TO_INSTANCE_USER.apply(savedUser);
  }

  @Override
  public OperationCompletionRS createRestorePasswordBid(RestorePasswordRQ rq, String baseUrl) {
    var email = NORMALIZE_EMAIL.apply(rq.getEmail());

    Optional<User> user = userRepository.findByEmail(email);
    if (user.isEmpty()) {
      return new OperationCompletionRS(EMAIL_HAS_BEEN_SENT);
    }

    if (user.get().getUserType() != UserType.INTERNAL) {
      log.info("Password recovery requested for non-internal user id={}, type={}; skipped",
          user.get().getId(), user.get().getUserType());
      return new OperationCompletionRS(EMAIL_HAS_BEEN_SENT);
    }

    if (baseUrl == null) {
      // Same answer as for a sent e-mail, so the response does not reveal the configuration or the account; the
      // missing rp.ui.base-url is reported at startup.
      log.debug("Password recovery requested for user id={} but rp.ui.base-url is not set; e-mail not sent",
          user.get().getId());
      return new OperationCompletionRS(EMAIL_HAS_BEEN_SENT);
    }

    boolean recentlyRequested = restorePasswordBidRepository.findByEmail(email)
        .map(RestorePasswordBid::getLastModified)
        .map(issuedAt -> issuedAt.plus(restorePasswordCooldown).isAfter(Instant.now()))
        .orElse(false);
    if (recentlyRequested) {
      log.info("Password recovery for user id={} was requested less than {} ago; e-mail not sent",
          user.get().getId(), restorePasswordCooldown);
      return new OperationCompletionRS(EMAIL_HAS_BEEN_SENT);
    }

    restorePasswordBidRepository.deleteByEmail(email);
    rq.setEmail(email);
    RestorePasswordBid bid = RestorePasswordBidConverter.TO_BID.apply(rq);
    restorePasswordBidRepository.save(bid);

    // Sent asynchronously and failures only logged, so neither the response time nor the response itself reveals
    // whether the address belongs to a registered internal account.
    var restoreLink = baseUrl + "#login?reset=" + bid.getUuid();
    var login = user.get().getLogin();
    var userId = user.get().getId();
    try {
      emailExecutorService.execute(() -> {
        try {
          emailServiceFactory.getDefaultEmailService(true)
              .sendRestorePasswordEmail("Password recovery", new String[]{email}, restoreLink, login);
        } catch (Exception e) {
          log.warn("Unable to send password recovery e-mail for user id={}", userId, e);
        }
      });
    } catch (TaskRejectedException e) {
      log.warn("Password recovery e-mail for user id={} was not queued: {}", userId, e.getMessage());
    }

    return new OperationCompletionRS(EMAIL_HAS_BEEN_SENT);
  }

  @Override
  public OperationCompletionRS resetPassword(ResetPasswordRQ request) {
    var bid = restorePasswordBidRepository.findById(request.getUuid())
        .orElseThrow(() -> new ReportPortalException(
            ACCESS_DENIED, "The password change link is no longer valid."));

    if (isExpired(bid)) {
      throw new ReportPortalException(ACCESS_DENIED, "The password change link is no longer valid.");
    }

    User user = userRepository.findByEmail(NORMALIZE_EMAIL.apply(bid.getEmail()))
        .orElseThrow(() -> new ReportPortalException(USER_NOT_FOUND));

    expect(user.getUserType(), equalTo(UserType.INTERNAL)).verify(
        BAD_REQUEST_ERROR, "Unable to change password for external user");

    userMutationService.updatePassword(user, request.getPassword());
    userRepository.save(user);
    restorePasswordBidRepository.deleteById(request.getUuid());

    return new OperationCompletionRS("Password has been changed");
  }

  @Override
  public YesNoRS isResetPasswordBidExist(String uuid) {
    boolean exists = restorePasswordBidRepository.findById(uuid)
        .filter(bid -> !isExpired(bid))
        .isPresent();
    return new YesNoRS(exists);
  }

  private boolean isExpired(RestorePasswordBid bid) {
    Instant issuedAt = bid.getLastModified();
    return issuedAt.plus(restorePasswordBidTtl).isBefore(Instant.now());
  }

  private User saveUser(NewUserRequest request) {
    userMutationService.checkEmailUniqueness(request.getEmail());
    var user = convert(request);
    try {
      userRepository.save(user);
    } catch (PersistenceException pe) {
      if (pe.getCause() instanceof ConstraintViolationException) {
        fail().withError(RESOURCE_ALREADY_EXISTS,
            ((ConstraintViolationException) pe.getCause()).getConstraintName());
      }
      throw new ReportPortalException("Error while User creating: " + pe.getMessage(), pe);
    } catch (Exception exp) {
      throw new ReportPortalException("Error while User creating: " + exp.getMessage(), exp);
    }
    return user;
  }

  private User convert(NewUserRequest request) {
    User user = new UserBuilder().fromNewUserRequest(request).get();
    ofNullable(request.getPassword()).ifPresent(
        password -> user.setPassword(passwordEncoder.encode(password)));
    return user;
  }
}
