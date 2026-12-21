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

package com.epam.reportportal.base.core.jasper;

import static org.assertj.core.api.Assertions.assertThat;

import com.epam.reportportal.base.core.jasper.constants.LaunchReportConstants;
import com.epam.reportportal.base.core.jasper.constants.OrganizationReportConstants;
import com.epam.reportportal.base.core.jasper.constants.ProjectReportConstants;
import com.epam.reportportal.base.core.jasper.constants.UserReportConstants;
import com.epam.reportportal.base.core.jasper.impl.AbstractJasperReportHandler;
import com.epam.reportportal.base.core.jasper.impl.LaunchJasperReportHandler;
import com.epam.reportportal.base.core.jasper.impl.OrganizationJasperReportHandler;
import com.epam.reportportal.base.core.jasper.impl.ProjectJasperReportHandler;
import com.epam.reportportal.base.core.jasper.impl.UserJasperReportHandler;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JREmptyDataSource;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.data.JRBeanCollectionDataSource;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * Verifies that every supported report type/format produces a document with real content, not just a non-empty byte
 * array. A missing runtime dependency (e.g. OpenPDF for PDF, POI for XLS, fonts) used to result in silently empty
 * documents, because {@link JasperReportRender} swallows fill errors and returns an empty {@link JasperPrint}.
 */
class JasperReportRenderTest {

  private static final String LAUNCH_NAME = "Demo launch #1";
  private static final String LAUNCH_DESCRIPTION = "nightly regression";
  private static final String LAUNCH_OWNER = "jane.owner";
  private static final String ITEM_NAME = "login test";

  private static UserJasperReportHandler userHandler;
  private static ProjectJasperReportHandler projectHandler;
  private static OrganizationJasperReportHandler organizationHandler;
  private static LaunchJasperReportHandler launchHandler;

  @BeforeAll
  static void compileTemplates() throws Exception {
    JasperReportRender render = new JasperReportRender(new DefaultResourceLoader());
    userHandler = new UserJasperReportHandler(render);
    projectHandler = new ProjectJasperReportHandler(render);
    organizationHandler = new OrganizationJasperReportHandler(render);
    launchHandler = new LaunchJasperReportHandler(render);
  }

  @ParameterizedTest
  @EnumSource(value = ReportFormat.class, names = {"CSV", "TEXT_CSV"})
  void shouldExportUsersWithContent(ReportFormat format) {
    Map<String, Object> row = new HashMap<>();
    row.put(UserReportConstants.FULL_NAME, "Jane Doe");
    row.put(UserReportConstants.TYPE, "INTERNAL");
    row.put(UserReportConstants.EMAIL, "jane@example.com");
    row.put(UserReportConstants.LAST_LOGIN, "2026-01-01T00:00:00Z");
    row.put(UserReportConstants.ORGS_COUNT, 3L);

    JasperPrint print = userHandler.getJasperPrint(null, new JRBeanCollectionDataSource(List.of(row)));
    assertHasPages(print);

    String csv = exportText(userHandler, format, print);
    assertThat(csv).contains(
        UserReportConstants.FULL_NAME, UserReportConstants.EMAIL, UserReportConstants.ORGS_COUNT,
        "Jane Doe", "INTERNAL", "jane@example.com", "2026-01-01T00:00:00Z", "3"
    );
  }

  @ParameterizedTest
  @EnumSource(value = ReportFormat.class, names = {"CSV", "TEXT_CSV"})
  void shouldExportProjectsWithContent(ReportFormat format) {
    Map<String, Object> row = new HashMap<>();
    row.put(ProjectReportConstants.PROJECT_NAME, "demo_project");
    row.put(ProjectReportConstants.PROJECT_TYPE, "INTERNAL");
    row.put(ProjectReportConstants.ORGANIZATION, "epam_org");
    row.put(ProjectReportConstants.MEMBERS, 2);
    row.put(ProjectReportConstants.LAUNCHES, 37);
    row.put(ProjectReportConstants.LAST_LAUNCH_DATE, "2026-01-01T00:00:00Z");

    JasperPrint print = projectHandler.getJasperPrint(null, new JRBeanCollectionDataSource(List.of(row)));
    assertHasPages(print);

    String csv = exportText(projectHandler, format, print);
    assertThat(csv).contains(
        ProjectReportConstants.PROJECT_NAME, ProjectReportConstants.ORGANIZATION,
        "demo_project", "INTERNAL", "epam_org", "37", "2026-01-01T00:00:00Z"
    );
  }

  @ParameterizedTest
  @EnumSource(value = ReportFormat.class, names = {"CSV", "TEXT_CSV"})
  void shouldExportOrganizationsWithContent(ReportFormat format) {
    Map<String, Object> row = new HashMap<>();
    row.put(OrganizationReportConstants.NAME, "epam_org");
    row.put(OrganizationReportConstants.TYPE, "EXTERNAL");
    row.put(OrganizationReportConstants.PROJECTS, 2);
    row.put(OrganizationReportConstants.MEMBERS, 5);
    row.put(OrganizationReportConstants.LAUNCHES, 41);
    row.put(OrganizationReportConstants.LAST_LAUNCH_DATE, "2026-01-01T00:00:00Z");

    JasperPrint print = organizationHandler.getJasperPrint(null, new JRBeanCollectionDataSource(List.of(row)));
    assertHasPages(print);

    String csv = exportText(organizationHandler, format, print);
    assertThat(csv).contains(
        OrganizationReportConstants.NAME, OrganizationReportConstants.TYPE,
        "epam_org", "EXTERNAL", "41", "2026-01-01T00:00:00Z"
    );
  }

  @Test
  void shouldExportLaunchPdfWithContent() throws IOException {
    JasperPrint print = launchHandler.getJasperPrint(launchParams(ReportFormat.PDF), new JREmptyDataSource());
    assertHasPages(print);

    byte[] pdf = launchHandler.exportReportBytes(ReportFormat.PDF, print);
    assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

    PdfReader reader = new PdfReader(pdf);
    try {
      assertThat(reader.getNumberOfPages()).isPositive();
      PdfTextExtractor extractor = new PdfTextExtractor(reader);
      StringBuilder text = new StringBuilder();
      for (int page = 1; page <= reader.getNumberOfPages(); page++) {
        text.append(extractor.getTextFromPage(page)).append('\n');
      }
      assertThat(text.toString()).contains(
          "Launch name:", LAUNCH_NAME, LAUNCH_DESCRIPTION, LAUNCH_OWNER, ITEM_NAME
      );
    } finally {
      reader.close();
    }
  }

  @Test
  void shouldExportLaunchHtmlWithContent() {
    JasperPrint print = launchHandler.getJasperPrint(launchParams(ReportFormat.HTML), new JREmptyDataSource());
    assertHasPages(print);

    String html = new String(launchHandler.exportReportBytes(ReportFormat.HTML, print), StandardCharsets.UTF_8);
    assertThat(html).contains("<table", LAUNCH_NAME, LAUNCH_DESCRIPTION, LAUNCH_OWNER, ITEM_NAME);
  }

  @Test
  void shouldExportLaunchXlsWithContent() throws IOException {
    JasperPrint print = launchHandler.getJasperPrint(launchParams(ReportFormat.XLS), new JREmptyDataSource());
    assertHasPages(print);

    byte[] xls = launchHandler.exportReportBytes(ReportFormat.XLS, print);
    try (HSSFWorkbook workbook = new HSSFWorkbook(new ByteArrayInputStream(xls))) {
      assertThat(workbook.getNumberOfSheets()).isPositive();
      assertThat(readAllCells(workbook)).contains(LAUNCH_NAME, LAUNCH_DESCRIPTION, LAUNCH_OWNER, ITEM_NAME);
    }
  }

  private static void assertHasPages(JasperPrint print) {
    assertThat(print).isNotNull();
    assertThat(print.getPages())
        .as("Report was not filled (template fill failed or produced no pages)")
        .isNotEmpty();
    assertThat(print.getPages().getFirst().getElements()).isNotEmpty();
  }

  private static String exportText(AbstractJasperReportHandler<?> handler, ReportFormat format, JasperPrint print) {
    byte[] bytes = handler.exportReportBytes(format, print);
    assertThat(bytes).isNotEmpty();
    return new String(bytes, StandardCharsets.UTF_8);
  }

  private static String readAllCells(HSSFWorkbook workbook) {
    DataFormatter formatter = new DataFormatter();
    StringBuilder content = new StringBuilder();
    for (Sheet sheet : workbook) {
      for (Row row : sheet) {
        for (Cell cell : row) {
          content.append(formatter.formatCellValue(cell)).append('\n');
        }
      }
    }
    return content.toString();
  }

  /**
   * Mirrors how {@code LaunchReportService} builds parameters for the launch report.
   */
  private static Map<String, Object> launchParams(ReportFormat format) {
    Map<String, Object> params = new HashMap<>();
    params.put(LaunchReportConstants.LAUNCH_NAME, LAUNCH_NAME);
    params.put(LaunchReportConstants.LAUNCH_DESC, LAUNCH_DESCRIPTION);
    params.put(LaunchReportConstants.OWNER, LAUNCH_OWNER);
    params.put(LaunchReportConstants.DURATION, "1s");
    params.put(LaunchReportConstants.TOTAL, 1);
    params.put(LaunchReportConstants.PASSED, 1);
    params.put(LaunchReportConstants.FAILED, 0);
    params.put(LaunchReportConstants.SKIPPED, 0);
    params.put(LaunchReportConstants.AB, 0);
    params.put(LaunchReportConstants.PB, 0);
    params.put(LaunchReportConstants.SI, 0);
    params.put(LaunchReportConstants.ND, 0);
    params.put(LaunchReportConstants.TI, 0);
    params.put(LaunchReportConstants.TEST_ITEMS, List.of(new LaunchItemRow()));
    if (!ReportFormat.PDF.equals(format)) {
      params.put(JRParameter.IS_IGNORE_PAGINATION, true);
    }
    return params;
  }

  public static class LaunchItemRow {

    public String getType() {
      return "STEP";
    }

    public String getName() {
      return ITEM_NAME;
    }

    public Double getDuration() {
      return 1.5d;
    }

    public String getStatus() {
      return "PASSED";
    }

    public Integer getTotal() {
      return 1;
    }

    public Integer getPassed() {
      return 1;
    }

    public Integer getFailed() {
      return 0;
    }

    public Integer getSkipped() {
      return 0;
    }

    public Integer getAutomationBug() {
      return 0;
    }

    public Integer getProductBug() {
      return 0;
    }

    public Integer getSystemIssue() {
      return 0;
    }

    public Integer getNoDefect() {
      return 0;
    }

    public Integer getToInvestigate() {
      return 0;
    }
  }
}
