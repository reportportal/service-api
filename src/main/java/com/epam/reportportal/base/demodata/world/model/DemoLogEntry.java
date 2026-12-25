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

package com.epam.reportportal.base.demodata.world.model;

/**
 * One log of an item.
 *
 * @param level      lower-case level as exported ({@code info}, {@code debug}, {@code error}, ...)
 * @param offsetMs   log time, milliseconds from T0
 * @param message    markdown message
 * @param attachment path of the attached file under {@code attachments/}, or {@code null}
 */
public record DemoLogEntry(String level, long offsetMs, String message, String attachment) {

}
