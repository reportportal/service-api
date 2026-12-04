package com.epam.reportportal.base.ws.resolver;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestPlanCriteriaConstant.CRITERIA_TMS_TEST_PLAN_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestPlanCriteriaConstant.CRITERIA_TMS_TEST_PLAN_NAME_OR_MILESTONE_NAME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlan;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.OffsetRequest;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.Sort;
import org.springframework.web.context.request.NativeWebRequest;

class OffsetArgumentResolverTest {

  private final OffsetArgumentResolver resolver = new OffsetArgumentResolver();

  @Test
  void resolveArgument_sortByFilterOnlyCriteria_shouldThrowIncorrectSortingParameters() {
    NativeWebRequest request = requestWithSort(CRITERIA_TMS_TEST_PLAN_NAME_OR_MILESTONE_NAME + ",asc");

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> resolver.resolveArgument(testPlanParameter(), null, request, null));

    assertEquals(ErrorType.INCORRECT_SORTING_PARAMETERS, exception.getErrorType());
  }

  @Test
  void resolveArgument_sortBySortableCriteria_shouldReturnSort() {
    NativeWebRequest request = requestWithSort(CRITERIA_TMS_TEST_PLAN_NAME + ",desc");

    OffsetRequest offsetRequest = (OffsetRequest) resolver.resolveArgument(testPlanParameter(),
        null, request, null);

    assertEquals(Sort.Direction.DESC,
        offsetRequest.getSort().getOrderFor(CRITERIA_TMS_TEST_PLAN_NAME).getDirection());
  }

  private static MethodParameter testPlanParameter() {
    PagingOffset pagingOffset = mock(PagingOffset.class);
    doReturn(TmsTestPlan.class).when(pagingOffset).sortable();
    MethodParameter parameter = mock(MethodParameter.class);
    when(parameter.getParameterAnnotation(PagingOffset.class)).thenReturn(pagingOffset);
    return parameter;
  }

  private static NativeWebRequest requestWithSort(String sort) {
    NativeWebRequest request = mock(NativeWebRequest.class);
    when(request.getParameterValues("sort")).thenReturn(new String[]{sort});
    return request;
  }
}
