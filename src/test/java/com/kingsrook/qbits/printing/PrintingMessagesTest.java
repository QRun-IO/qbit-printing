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


import java.util.List;
import java.util.Map;
import java.util.Set;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.exceptions.QPermissionDeniedException;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepInput;
import com.kingsrook.qqq.backend.core.model.session.QUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;


/*******************************************************************************
 ** The sentences a refused person reads: what happened, what to do next, the
 ** host's own name for its application, and never a framework's name.
 *******************************************************************************/
class PrintingMessagesTest
{
   /***************************************************************************
    ** Each fixture owns its native context.
    ***************************************************************************/
   @AfterEach
   void clear()
   {
      QContext.clear();
   }



   /***************************************************************************
    ** Without a host setting the sentences use neutral words; the three grants
    ** each name what the person may not do and what to ask an administrator for.
    ***************************************************************************/
   @Test
   void refusalsSayWhatHappenedAndWhatToAskFor() throws Exception
   {
      PrintingProcessesTest.fixture();
      QContext.getQSession().setPermissions(Set.of());
      assertEquals("You are signed in to this application, but your account is not allowed to manage print stations. Ask an administrator to give you the printing administrator role.",
         assertThrows(QPermissionDeniedException.class, () -> new PrintingAdminPermission().checkPermissionsThrowing(new RunBackendStepInput(), null)).getMessage());
      assertEquals("You are signed in to this application, but your account is not allowed to use printing. Ask an administrator to give you the printing operator role.",
         assertThrows(QPermissionDeniedException.class, () -> new PrintingOperatorPermission().checkPermissionsThrowing(new RunBackendStepInput(), null)).getMessage());
      assertEquals("You are signed in to this application, but your account is not allowed to delete print stations and printers. Ask an administrator to give you the permission to delete print stations and printers, in addition to the printing administrator role.",
         assertThrows(QPermissionDeniedException.class, () -> new PrintingDeletePermission().checkPermissionsThrowing(new RunBackendStepInput(), null)).getMessage());
      QContext.getQSession().setPermissions(Set.of("printing_admin"));
      QContext.getQSession().setSecurityKeyValues(Map.of());
      assertEquals("You are signed in to this application, but your account is not set up for printing in this organization. Ask an administrator to give your account printing access for your organization.",
         assertThrows(QPermissionDeniedException.class, PrintingProcesses::currentService).getMessage());
   }



   /***************************************************************************
    ** A host that supplies its display name has its users read that name; a
    ** blank setting keeps the neutral default. Nobody signed in is told to sign in.
    ***************************************************************************/
   @Test
   void hostDisplayNameIsUsedOnlyWhenTheHostProvidesOne() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      PrintingQBitConfig config = (PrintingQBitConfig) fixture.instance().getQBits().values().iterator().next().getConfig();
      assertEquals("this application", config.getProductName());
      assertEquals("this application", PrintingMessages.productName());
      config.withProductName("  Example Warehouse  ");
      assertEquals("Example Warehouse", PrintingMessages.productName());
      QContext.getQSession().setPermissions(Set.of());
      assertEquals("You are signed in to Example Warehouse, but your account is not allowed to manage print stations. Ask an administrator to give you the printing administrator role.",
         assertThrows(QPermissionDeniedException.class, () -> new PrintingAdminPermission().checkPermissionsThrowing(new RunBackendStepInput(), null)).getMessage());
      QContext.getQSession().setPermissions(Set.of("printing_admin"));
      QContext.getQSession().setUser(new QUser());
      assertEquals("Sign in to Example Warehouse to control a print station.",
         assertThrows(QException.class, () -> PrintingDeviceProcesses.actor(new RunBackendStepInput())).getMessage());
      config.withProductName(" ");
      assertEquals("this application", PrintingMessages.productName());
      config.withProductName(null);
      assertEquals("this application", PrintingMessages.productName());
      QContext.clear();
      assertEquals("this application", PrintingMessages.productName());
      assertEquals("Sign in to this application to use printing.",
         assertThrows(QPermissionDeniedException.class, () -> new PrintingOperatorPermission().checkPermissionsThrowing(new RunBackendStepInput(), null)).getMessage());
   }



   /***************************************************************************
    ** No sentence a route or a screen can return names a framework.
    ***************************************************************************/
   @Test
   void noSentenceNamesAFramework()
   {
      for(String sentence : List.of(PrintingMessages.HTTP_STATION_REFUSED, PrintingMessages.HTTP_OPERATOR_REFUSED, PrintingMessages.HTTP_ADMIN_REFUSED, PrintingMessages.HTTP_ENROLL_NEEDS_SIGN_IN,
         PrintingMessages.notSetUpForPrinting(), PrintingMessages.notAllowed(true, PrintingMessages.MANAGE_STATIONS, PrintingMessages.ADMIN_GRANT), PrintingMessages.notAllowed(false, PrintingMessages.USE_PRINTING, PrintingMessages.OPERATOR_GRANT)))
      {
         assertFalse(sentence.contains("QQQ"), sentence);
      }
      assertEquals("You are signed in, but your account or this print station is not allowed to do this. Ask an administrator to check that you have the printing administrator role and that this print station still has access.",
         PrintingMessages.HTTP_STATION_REFUSED);
      assertEquals("You are signed in, but your account is not allowed to print here. Ask an administrator to check that you have the printing operator role and that the printer is approved.",
         PrintingMessages.HTTP_OPERATOR_REFUSED);
   }
}
