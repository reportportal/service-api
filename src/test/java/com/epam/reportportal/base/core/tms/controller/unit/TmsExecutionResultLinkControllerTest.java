package com.epam.reportportal.base.core.tms.controller.unit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.core.tms.controller.TmsExecutionResultLinkController;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class TmsExecutionResultLinkControllerTest {

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"   ", "/", "//"})
  void createResultLink_ShouldFailWhenPublicBaseUrlIsNotConfigured(String publicBaseUrl) {
    // the check runs before any collaborator is used, so none is needed here
    var controller = new TmsExecutionResultLinkController(null, null, null, null, publicBaseUrl);

    var exception = assertThrows(ReportPortalException.class,
        () -> controller.createResultLink("project", 1L, 1L, null, null));

    assertEquals(ErrorType.TMS_RESULT_LINK_NOT_CONFIGURED, exception.getErrorType());
    assertTrue(exception.getMessage().contains("rp.tms.execution-link.public-base-url"));
  }
}
