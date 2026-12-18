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


import com.kingsrook.qqq.backend.core.actions.permissions.UseOtherPermissionNameCustomPermissionChecker;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.exceptions.QPermissionDeniedException;
import com.kingsrook.qqq.backend.core.model.actions.AbstractActionInput;
import com.kingsrook.qqq.backend.core.model.metadata.permissions.MetaDataWithPermissionRules;
import org.jspecify.annotations.Nullable;


/*******************************************************************************
 ** Deleting a print station or a printer needs its own grant, printing_delete,
 ** in addition to printing_admin: an administrator who may pause, approve and
 ** revoke does not delete records unless a host grants this permission too.
 *******************************************************************************/
public class PrintingDeletePermission extends UseOtherPermissionNameCustomPermissionChecker
{
   public static final String NAME = "printing_delete";



   /***************************************************************************
    ** Expose the permission in QQQ's available-permission catalog.
    ***************************************************************************/
   public PrintingDeletePermission()
   {
      withPermissionName(NAME);
   }



   /***************************************************************************
    ** Both grants are required; neither implies the other.
    ***************************************************************************/
   @Override
   public void checkPermissionsThrowing(AbstractActionInput input, @Nullable MetaDataWithPermissionRules metadata) throws QPermissionDeniedException
   {
      if(QContext.getQSession() == null || !QContext.getQSession().hasPermission(NAME) || !QContext.getQSession().hasPermission("printing_admin"))
      {
         throw new QPermissionDeniedException(PrintingMessages.notAllowed(QContext.getQSession() != null, PrintingMessages.DELETE, PrintingMessages.DELETE_GRANT));
      }
   }
}
