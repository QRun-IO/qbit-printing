/*
 * Copyright (c) 2026 Kingsrook, LLC
 * SPDX-License-Identifier: Apache-2.0
 */

/*
 * QQQ - Low-code Application Framework for Engineers.
 * Copyright (C) 2026.  Kingsrook, LLC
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


import com.kingsrook.qqq.backend.core.actions.permissions.UseOtherPermissionNameCustomPermissionChecker;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.exceptions.QPermissionDeniedException;
import com.kingsrook.qqq.backend.core.model.actions.AbstractActionInput;
import com.kingsrook.qqq.backend.core.model.metadata.permissions.MetaDataWithPermissionRules;
import org.jspecify.annotations.Nullable;


/*******************************************************************************
 ** The operator grant: submit print jobs and read, without changing anything,
 ** the print stations, printers and print jobs of the tenant. It grants no
 ** management of a print station or printer and no read of the control or
 ** deletion history.
 *******************************************************************************/
public class PrintingOperatorPermission extends UseOtherPermissionNameCustomPermissionChecker
{
   /***************************************************************************
    ** Expose the role to standard host permission assignment.
    ***************************************************************************/
   public PrintingOperatorPermission()
   {
      withPermissionName("printing_operator");
   }


   /***************************************************************************
    ** Administrators retain submission access; operators receive no other role.
    ***************************************************************************/
   @Override
   public void checkPermissionsThrowing(AbstractActionInput input, @Nullable MetaDataWithPermissionRules metadata) throws QPermissionDeniedException
   {
      if(QContext.getQSession() == null || (!QContext.getQSession().hasPermission("printing_operator") && !QContext.getQSession().hasPermission("printing_admin")))
      {
         throw new QPermissionDeniedException(PrintingMessages.notAllowed(QContext.getQSession() != null, PrintingMessages.USE_PRINTING, PrintingMessages.OPERATOR_GRANT));
      }
   }
}