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

package com.epam.reportportal.base.core.logging;

import ch.qos.logback.classic.Logger;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;


/**
 * Request and response logging for the HTTP API.
 *
 * @author Konstantin Antipin
 */
@Aspect
public class HttpLoggingAspect {

  private static final String READABLE_CONTENT_TYPES = "text/plain text/html text/xml application/json application/xml application/hal+xml application/hal+json";

  private static final String NEWLINE = "\n";
  private static final String BODY_DENOMINATOR = "-- Body --";
  private static final String BODY_BINARY_MARK = "<binary body>";

  private static final AtomicLong COUNTER = new AtomicLong();

  private static final List<String> SENSITIVE_HEADERS = List.of(HttpHeaders.AUTHORIZATION);

  @Autowired
  private JsonMapper objectMapper;

  @Around("execution(public * *(..)) && @annotation(annotation)")
  public Object log(ProceedingJoinPoint joinPoint, HttpLogging annotation) throws Throwable {

    Logger logger = (Logger) LoggerFactory.getLogger(joinPoint.getTarget().getClass());

    Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();

    HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
    Object requestBody = getBody(joinPoint, method);

    String prefix = method.getName();

    long requestCount = COUNTER.incrementAndGet();

    if (logger.isDebugEnabled()) {
      logger.debug(formatRequestRecord(requestCount, prefix, request, requestBody, annotation));
    }

    Object response;

    long start = System.currentTimeMillis();
    try {
      response = joinPoint.proceed();
      long executionTime = System.currentTimeMillis() - start;
      if (logger.isDebugEnabled()) {
        logger.debug(
            formatResponseRecord(requestCount, prefix, response, annotation, executionTime));
      }
    } catch (Throwable throwable) {
      // the exception handler logs it too, with the stack trace when it is a server error
      logger.warn(" ({}) - Error: {}", requestCount, throwable.toString());
      throw throwable;
    }

    return response;
  }

  protected Object getBody(ProceedingJoinPoint joinPoint, Method method) {
    Object body = null;
    Object[] args = joinPoint.getArgs();
    Parameter[] parameters = method.getParameters();
    for (int i = 0; i < parameters.length; i++) {
      Object arg = args[i];

      if (arg != null) {
        if (arg instanceof MultipartHttpServletRequest request) {
          body = BODY_BINARY_MARK;
          break;
        } else if (parameters[i].isAnnotationPresent(RequestBody.class)) {
          body = arg;
          break;
        } else if (arg instanceof HttpEntity httpEntity) {
          body = httpEntity.getBody();
          break;
        }
      }
    }
    return body;
  }

  protected String formatRequestRecord(long count, String prefix, HttpServletRequest request,
      Object body, HttpLogging annotation) throws Exception {
    StringBuilder record = new StringBuilder();

    // uri
    record.append(prefix)
        .append(" (").append(count).append(')').append(" - Request")
        .append(NEWLINE).append(' ').append(request.getMethod())
        .append(' ')
        .append(URLDecoder.decode(request.getRequestURI(), StandardCharsets.UTF_8.displayName()));

    // headers
    if (annotation.logHeaders()) {
      Enumeration<String> names = request.getHeaderNames();
      while (names.hasMoreElements()) {
        String name = names.nextElement();
        if (containsSensitive(name)) {
          continue;
        }
        Enumeration<String> values = request.getHeaders(name);
        record.append(NEWLINE).append(' ').append(name).append(':');
        boolean comma = false;
        while (values.hasMoreElements()) {
          if (comma) {
            record.append(',');
          } else {
            comma = true;
          }
          record.append(' ').append(values.nextElement());
        }
      }
    }

    // body
    if (body != null && annotation.logRequestBody()) {
      try {
        record.append(NEWLINE).append(' ').append(BODY_DENOMINATOR)
            .append(NEWLINE).append(' ').append(objectMapper.writeValueAsString(body));
      } catch (JacksonException _) {
        // ignore
      }
    }

    return record.toString();
  }

  private boolean containsSensitive(String name) {
    return SENSITIVE_HEADERS.stream()
        .anyMatch(sh -> sh.equalsIgnoreCase(name));
  }

  protected String formatResponseRecord(long count, String prefix, Object response,
      HttpLogging annotation, long executionTime) throws Exception {
    AtomicBoolean binaryBody = new AtomicBoolean(false);
    StringBuilder record = new StringBuilder();

    record.append(prefix).append(" (").append(count).append(')').append(" - Response ");
    if (annotation.logExecutionTime()) {
      record.append(" (").append(executionTime).append(" ms)");
    }

    if (response instanceof ResponseEntity responseEntity) {
      HttpStatus status = HttpStatus.resolve(responseEntity.getStatusCode().value());
      record.append(NEWLINE).append(' ').append(status).append(" - ")
          .append(status.getReasonPhrase());

      if (annotation.logHeaders()) {
        HttpHeaders headers = responseEntity.getHeaders();
        headers.forEach((name, values) -> {
          record.append(NEWLINE).append(' ').append(name).append(':');
          boolean comma = false;
          for (String value : values) {
            if (HttpHeaders.CONTENT_TYPE.equals(name) && !readableContent(value)) {
              binaryBody.set(true);
            }
            if (comma) {
              record.append(',');
            } else {
              comma = true;
            }
            record.append(' ').append(value);
          }
        });
      }

      if (annotation.logResponseBody()) {
        record.append(NEWLINE).append(' ').append(BODY_DENOMINATOR);
        if (binaryBody.get()) {
          record.append(NEWLINE).append(' ').append('"').append(BODY_BINARY_MARK).append('"');
        } else {
          try {
            record.append(NEWLINE).append(' ')
                .append(objectMapper.writeValueAsString(((ResponseEntity<?>) response).getBody()));
          } catch (JacksonException _) {
            record.append(NEWLINE).append(' ')
                .append(((ResponseEntity<String>) response).getBody());
          }
        }
      }
    } else {
      if (annotation.logResponseBody()) {
        record.append(NEWLINE).append(' ').append("Status").append(" - ")
            .append("OK (method return)");
        record.append(NEWLINE).append(' ').append(BODY_DENOMINATOR);
        try {
          record.append(NEWLINE).append(' ').append(objectMapper.writeValueAsString(response));
        } catch (JacksonException _) {
          // ignore
        }
      }
    }

    return record.toString();
  }

  protected boolean readableContent(String value) {
    int idx = value.indexOf(';');
    return READABLE_CONTENT_TYPES.contains(value.substring(0, idx > 0 ? idx : value.length()));
  }
}
