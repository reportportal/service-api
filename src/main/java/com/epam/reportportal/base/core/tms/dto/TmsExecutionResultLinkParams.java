package com.epam.reportportal.base.core.tms.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The query parameters of a signed result link. They are optional at the binding level so that a link with a missing
 * part is rejected as an invalid link instead of failing request binding.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TmsExecutionResultLinkParams {

  /**
   * ID of the user who issued the link.
   */
  private Long uid;

  /**
   * Expiry of the link, seconds since the epoch.
   */
  private Long exp;

  /**
   * HMAC signature of the link.
   */
  private String sig;
}
