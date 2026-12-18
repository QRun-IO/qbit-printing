/*
 * Copyright (c) 2021-2025 Kingsrook, LLC
 * SPDX-License-Identifier: Apache-2.0
 */

/*
 * QQQ - Low-code Application Framework for Engineers.
 * Copyright (C) 2021-2025.  Kingsrook, LLC
 * 651 N Broad St Ste 205 # 6917 | Middletown DE 19709 | United States
 * contact@kingsrook.com
 * https://github.com/Kingsrook/
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.kingsrook.qbits.printing;


/*******************************************************************************
 ** The words an administrator reads for the two things printing manages. Every
 ** label, action label, preview and message is built from these constants, so
 ** a different choice of name is one edit here. Table, field and process names
 ** (printing_device, printingEnrollDevice, ...) and the agent wire protocol do
 ** not change with them.
 **
 ** - Station: the computer that runs the print client (table printing_device).
 ** - Printer: a physical printer, seen as a Windows print queue that a station
 **   shares (table printing_printer).
 *******************************************************************************/
public final class PrintingNames
{
   public static final String STATION = "Print station";
   public static final String STATIONS = "Print stations";
   public static final String STATION_LOWER = "print station";
   public static final String STATIONS_LOWER = "print stations";
   public static final String PRINTER = "Printer";
   public static final String PRINTERS = "Printers";
   public static final String PRINTER_LOWER = "printer";
   public static final String PRINTERS_LOWER = "printers";



   /***************************************************************************
    ** Constants only.
    ***************************************************************************/
   private PrintingNames()
   {
   }
}
