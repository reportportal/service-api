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

package com.epam.reportportal.base.exception.handler;

import com.epam.reportportal.base.exception.ExceptionMappings;
import com.epam.reportportal.base.exception.forwarding.ClientResponseForwardingExceptionHandler;
import com.epam.reportportal.base.exception.forwarding.ResponseForwardingException;
import com.epam.reportportal.base.exception.rest.DefaultErrorResolver;
import com.epam.reportportal.base.exception.rest.ReportPortalExceptionResolver;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorRS;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import jakarta.servlet.http.HttpServletResponse;
import io.swagger.v3.oas.annotations.Hidden;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * Global exception handler for the application's REST controllers. Provides centralized handling of various exceptions
 * and maps them to appropriate HTTP responses.
 */
@RestControllerAdvice(value = {
    "com.epam.reportportal.base.ws.controller",
    "com.epam.reportportal.base.core.tms.controller",
    "com.epam.reportportal.base.demodata",
    "com.epam.reportportal.base.reporting.async.controller"
})
@Log4j2
@Order(1)
public class GlobalExceptionHandler {

  private final DefaultErrorResolver defaultErrorResolver;
  @Autowired
  private ReportPortalExceptionResolver reportPortalExceptionResolver;
  @Autowired
  ClientResponseForwardingExceptionHandler clientResponseForwardingExceptionHandler;

  public GlobalExceptionHandler() {
    this.defaultErrorResolver = new DefaultErrorResolver(ExceptionMappings.DEFAULT_MAPPING);
  }

  @ExceptionHandler({
      MethodArgumentNotValidException.class,
      HandlerMethodValidationException.class,
      MethodArgumentTypeMismatchException.class,
      HttpMessageNotReadableException.class,
      MissingServletRequestPartException.class,
      MissingServletRequestParameterException.class,
      MissingPathVariableException.class,
      IllegalArgumentException.class,
      UnsupportedOperationException.class,
      jakarta.validation.ConstraintViolationException.class,
      RestClientException.class
  })
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  public ErrorRS handleCustomBadRequest(Exception exception) {
    return defaultErrorResolver.resolveError(exception).errorRs();
  }

  @ExceptionHandler(ReportPortalException.class)
  public ResponseEntity<ErrorRS> handle(ReportPortalException exception) {
    var rs = reportPortalExceptionResolver.resolveError(exception);
    return ResponseEntity
        .status(rs.httpStatus())
        .contentType(MediaType.APPLICATION_JSON)
        .body(rs.errorRs());
  }

  @ExceptionHandler(AccessDeniedException.class)
  @ResponseStatus(HttpStatus.FORBIDDEN)
  public ErrorRS handle(AccessDeniedException exception) {
    return defaultErrorResolver.resolveError(exception).errorRs();
  }

  @ExceptionHandler({BadCredentialsException.class, LockedException.class})
  @ResponseStatus(HttpStatus.UNAUTHORIZED)
  public ErrorRS handle(AuthenticationException exception) {
    return defaultErrorResolver.resolveError(exception).errorRs();
  }

  // Hidden from the OpenAPI document: the forwarded response has the status and the body of the downstream
  // service, 401 is used only when it cannot be forwarded. Otherwise every operation gets a 401 "string" response.
  @Hidden
  @ExceptionHandler(ResponseForwardingException.class)
  @ResponseStatus(HttpStatus.UNAUTHORIZED)
  public ResponseEntity<String> handle(ResponseForwardingException exception) {
    return clientResponseForwardingExceptionHandler.resolveException(exception);
  }

  @ExceptionHandler(Exception.class)
  @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
  public ErrorRS handle(Exception exception, HttpServletResponse response) throws Exception {
    if (response.isCommitted()) {
      // The status and headers are already sent (e.g. a streamed export failed midway): an error
      // body would only be appended to the partial output and end it as a complete 200 response.
      // Rethrow so that the container aborts the connection.
      throw exception;
    }
    return defaultErrorResolver.resolveError(exception).errorRs();
  }

}
