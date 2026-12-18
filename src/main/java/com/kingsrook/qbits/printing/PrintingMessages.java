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


import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import com.kingsrook.qqq.backend.core.model.metadata.qbits.QBitMetaData;


/*******************************************************************************
 ** The sentences a person reads when printing refuses them. Each one says what
 ** happened and what to do next, in the words of the application the person is
 ** using: the host supplies its display name (PrintingQBitConfig.withProductName)
 ** and no product or framework name is written here.
 **
 ** Only wording lives here. The exception type, the HTTP status and the JSON
 ** field that carry a sentence are chosen by the caller and do not change with it.
 *******************************************************************************/
public final class PrintingMessages
{
   public static final String DEFAULT_PRODUCT_NAME = "this application";

   static final String MANAGE_STATIONS = "manage " + PrintingNames.STATIONS_LOWER;
   static final String ADMIN_GRANT = "printing administrator role";
   static final String USE_PRINTING = "use printing";
   static final String OPERATOR_GRANT = "printing operator role";
   static final String DELETE = "delete " + PrintingNames.STATIONS_LOWER + " and " + PrintingNames.PRINTERS_LOWER;
   static final String DELETE_GRANT = "permission to delete " + PrintingNames.STATIONS_LOWER + " and " + PrintingNames.PRINTERS_LOWER + ", in addition to the " + ADMIN_GRANT;

   ////////////////////////////////////////////////////////////////////////////////////////////
   // Returned by HTTP routes, where one sentence must cover every reason for a refusal so   //
   // that the answer does not tell a caller which check failed. No product name: the reader //
   // may be a program, and the print client shows its own sentence for the same status.     //
   ////////////////////////////////////////////////////////////////////////////////////////////
   static final String HTTP_STATION_REFUSED = "You are signed in, but your account or this " + PrintingNames.STATION_LOWER + " is not allowed to do this. Ask an administrator to check that you have the "
      + ADMIN_GRANT + " and that this " + PrintingNames.STATION_LOWER + " still has access.";
   static final String HTTP_OPERATOR_REFUSED = "You are signed in, but your account is not allowed to print here. Ask an administrator to check that you have the "
      + OPERATOR_GRANT + " and that the " + PrintingNames.PRINTER_LOWER + " is approved.";
   static final String HTTP_ADMIN_REFUSED = "Your account is not allowed to " + MANAGE_STATIONS + ". Ask an administrator to give you the " + ADMIN_GRANT + ".";
   static final String HTTP_ENROLL_NEEDS_SIGN_IN = "This server enrolls a " + PrintingNames.STATION_LOWER + " only for a signed-in person. Sign in from the print client, then enroll again.";



   /***************************************************************************
    ** Constants and wording only.
    ***************************************************************************/
   private PrintingMessages()
   {
   }



   /***************************************************************************
    ** What the host calls its application, or neutral words when the host did
    ** not say or no application is serving this thread.
    ***************************************************************************/
   public static String productName()
   {
      QInstance instance = QContext.getQInstance();
      if(instance != null && instance.getQBits() != null)
      {
         for(QBitMetaData metadata : instance.getQBits().values())
         {
            if(metadata.getConfig() instanceof PrintingQBitConfig config)
            {
               return config.getProductName();
            }
         }
      }
      return DEFAULT_PRODUCT_NAME;
   }



   /***************************************************************************
    ** The account is signed in and holds no printing access for the tenant this
    ** application prints for (the host did not give it the printing_tenant key).
    ***************************************************************************/
   static String notSetUpForPrinting()
   {
      return "You are signed in to " + productName() + ", but your account is not set up for printing in this organization. Ask an administrator to give your account printing access for your organization.";
   }



   /***************************************************************************
    ** A person who is not signed in is told to sign in; a person who is signed
    ** in and lacks the grant is told so, and whom to ask for what.
    ***************************************************************************/
   static String notAllowed(boolean signedIn, String activity, String grant)
   {
      return signedIn ? "You are signed in to " + productName() + ", but your account is not allowed to " + activity + ". Ask an administrator to give you the " + grant + "."
         : "Sign in to " + productName() + " to " + activity + ".";
   }
}
