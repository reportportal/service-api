package com.epam.reportportal.base.core.tms.sync.connector.jira;

import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.net.OutboundAddressGuard;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.ParseException;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class JiraHttpClient implements DisposableBean {

  private static final Logger LOGGER = LoggerFactory.getLogger(JiraHttpClient.class);
  private static final String AUTHORIZATION_HEADER = "Authorization";
  private static final String USER_AGENT_HEADER = "User-Agent";
  private static final String USER_AGENT_VALUE = "ReportPortal-TMS-Sync/1.0";

  private final CloseableHttpClient httpClient;
  private final OutboundAddressGuard outboundAddressGuard;

  public JiraHttpClient(
      @Value("${rp.tms.sync.jira.retry.max-retries:4}") int maxRetries,
      @Value("${rp.tms.sync.jira.retry.initial-interval-ms:5000}") long initialIntervalMs,
      @Value("${rp.tms.sync.jira.retry.max-interval-ms:60000}") long maxIntervalMs,
      @Value("${rp.tms.sync.jira.retry.status-codes:408,429,500,502,503,504}") String statusCodes,
      OutboundAddressGuard outboundAddressGuard) {
    this.outboundAddressGuard = outboundAddressGuard;
    var requestConfig = RequestConfig.custom()
        .setConnectTimeout(Timeout.ofSeconds(30))
        .setResponseTimeout(Timeout.ofSeconds(60))
        .build();

    // The validating resolver both rejects non-public targets and pins the resolved address the
    // connection uses, closing the DNS-rebinding window (SSRF guard).
    var connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
        .setMaxConnTotal(100)
        .setMaxConnPerRoute(20)
        .setDnsResolver(outboundAddressGuard.dnsResolver())
        .build();

    this.httpClient = HttpClients.custom()
        .setConnectionManager(connectionManager)
        .setDefaultRequestConfig(requestConfig)
        .setRetryStrategy(new JiraHttpRetryStrategy(maxRetries, initialIntervalMs, maxIntervalMs, statusCodes))
        .disableRedirectHandling()
        .build();
  }

  public InputStream downloadAttachmentStream(String jiraBaseUrl, String authorizationHeader, String contentUrl)
      throws IOException {
    URI jiraBaseUri;
    URI contentUri;
    try {
      jiraBaseUri = parseHttpsUrl(jiraBaseUrl);
      contentUri = parseHttpsUrl(contentUrl);
    } catch (URISyntaxException e) {
      throw new IOException("Jira base URL and attachment URL must be valid HTTPS URLs", e);
    }

    if (!hasSameOrigin(jiraBaseUri, contentUri)) {
      throw new IOException("Attachment URL must have the same origin as the Jira base URL");
    }

    LOGGER.info("Downloading attachment from URL: {}", contentUrl);

    var request = new HttpGet(contentUrl);
    request.setHeader(AUTHORIZATION_HEADER, authorizationHeader);
    request.setHeader(USER_AGENT_HEADER, USER_AGENT_VALUE);

    CloseableHttpResponse response = httpClient.execute(request);

    if (response.getCode() >= 400) {
      try {
        EntityUtils.consumeQuietly(response.getEntity());
      } finally {
        response.close();
      }
      throw new IOException("Failed to download attachment. HTTP Code: " + response.getCode());
    }

    if (response.getEntity() == null) {
      response.close();
      throw new IOException("Response body is null for URL: " + contentUrl);
    }

    InputStream originalStream;
    try {
      originalStream = response.getEntity().getContent();
    } catch (IOException | RuntimeException e) {
      try {
        response.close();
      } catch (IOException closeException) {
        e.addSuppressed(closeException);
      }
      throw e;
    }

    return new FilterInputStream(originalStream) {
      @Override
      public void close() throws IOException {
        try {
          super.close();
        } finally {
          response.close();
        }
      }
    };
  }

  public String get(String jiraBaseUrl, String authorizationHeader, String path) {
    validateJiraBaseUrl(jiraBaseUrl);
    var url = jiraBaseUrl.endsWith("/") ? jiraBaseUrl + path : jiraBaseUrl + "/" + path;

    var request = new HttpGet(url);
    request.setHeader(AUTHORIZATION_HEADER, authorizationHeader);
    request.setHeader("Accept", "application/json");
    request.setHeader(USER_AGENT_HEADER, USER_AGENT_VALUE);

    try (CloseableHttpResponse response = httpClient.execute(request)) {
      if (response.getCode() >= 400) {
        throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
            "Jira API request failed. HTTP Code: " + response.getCode());
      }
      if (response.getEntity() == null) {
        throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "Jira API response body is null");
      }
      return EntityUtils.toString(response.getEntity());
    } catch (IOException | ParseException e) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "Failed to execute Jira API request");
    }
  }

  public String post(String jiraBaseUrl, String authorizationHeader, String path, String jsonBody) {
    validateJiraBaseUrl(jiraBaseUrl);
    var url = jiraBaseUrl.endsWith("/") ? jiraBaseUrl + path : jiraBaseUrl + "/" + path;

    var request = new HttpPost(url);
    request.setHeader(AUTHORIZATION_HEADER, authorizationHeader);
    request.setHeader("Accept", "application/json");
    request.setHeader("Content-Type", "application/json");
    request.setHeader(USER_AGENT_HEADER, USER_AGENT_VALUE);
    request.setEntity(new StringEntity(jsonBody, ContentType.APPLICATION_JSON));

    try (CloseableHttpResponse response = httpClient.execute(request)) {
      if (response.getCode() >= 400) {
        throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
            "Jira API request failed. HTTP Code: " + response.getCode());
      }
      if (response.getEntity() == null) {
        throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "Jira API response body is null");
      }
      return EntityUtils.toString(response.getEntity());
    } catch (IOException | ParseException e) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "Failed to execute Jira API request");
    }
  }

  private void validateJiraBaseUrl(String jiraBaseUrl) {
    try {
      parseHttpsUrl(jiraBaseUrl);
    } catch (URISyntaxException e) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "Jira base URL must be a valid HTTPS URL");
    }
  }

  private URI parseHttpsUrl(String url) throws URISyntaxException {
    if (url == null) {
      throw new URISyntaxException("null", "URL must not be null");
    }

    URI uri = new URI(url);
    if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
      throw new URISyntaxException(url, "URL must use HTTPS and include a host");
    }
    // SSRF guard: reject private/loopback/link-local targets before any connection is attempted.
    outboundAddressGuard.assertAllowed(uri.getHost());
    return uri;
  }

  private boolean hasSameOrigin(URI first, URI second) {
    return first.getScheme().equalsIgnoreCase(second.getScheme())
        && first.getHost().equalsIgnoreCase(second.getHost())
        && effectivePort(first) == effectivePort(second);
  }

  private int effectivePort(URI uri) {
    return uri.getPort() == -1 ? 443 : uri.getPort();
  }

  @Override
  public void destroy() {
    try {
      httpClient.close();
    } catch (IOException e) {
      LOGGER.error("Failed to close Jira HTTP client", e);
    }
  }
}
