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
import com.kingsrook.qqq.backend.core.exceptions.QAuthenticationException;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.exceptions.QPermissionDeniedException;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.session.QSession;
import org.jspecify.annotations.Nullable;


/***************************************************************************
 ** Authorization of a print station: a device that authenticates as its own
 ** identity instead of under a person's sign-in.
 **
 ** A station session holds printing_station and not printing_admin. That
 ** permission alone opens nothing: no table, process or administrative
 ** route accepts it. It is honored only on the device routes, and only after
 ** the request has proved the one device bound to this identity. From then
 ** until the request ends (the proof is kept in the request's QContext, never
 ** on the session) the station may read the rows of that device and report
 ** for it: heartbeat, inventory, claim, content, job events, control poll and
 ** receipts. Every row it reads is checked to belong to that device.
 ***************************************************************************/
public final class PrintingStationAuthorization
{
   public static final String PERMISSION = "printing_station";
   private static final String PROVED_DEVICE = "printing.station.provedDevice";


   /** Static authorization facade. */
   private PrintingStationAuthorization()
   {
   }


   /** A session that is a station and nothing more. An administrator keeps the administrator rules. */
   public static boolean isStation()
   {
      QSession session = QContext.getQSession();
      return session != null && session.hasPermission(PERMISSION) && !session.hasPermission("printing_admin");
   }


   /** The device this request proved as a station, or null. A proof counts only for the session that made it. */
   // Identity ties the proof to the exact session object of this request; an equal-looking session never inherits it.
   @SuppressWarnings("ReferenceEquality")
   static @Nullable String provedDevice()
   {
      Proof proof = isStation() ? QContext.getObject(PROVED_DEVICE, Proof.class).orElse(null) : null;
      return proof != null && proof.session == QContext.getQSession() ? proof.device : null;
   }


   /***************************************************************************
    ** Prove the station's device: the identity, the tenant, the device token
    ** and the binding of that device to this identity are all required. A
    ** station never binds an existing device; it is bound when it enrolls.
    ***************************************************************************/
   static String device(@Nullable String id, @Nullable String token, boolean bind) throws Exception
   {
      QSession session = QContext.getQSession();
      if(session == null || session.getUser() == null || session.getUser().getIdReference() == null || session.getUser().getIdReference().isBlank())
      {
         throw new QAuthenticationException("Sign in to continue");
      }
      if(bind || id == null || token == null)
      {
         throw new QPermissionDeniedException("A print station uses only the device it enrolled");
      }
      QContext.removeObject(PROVED_DEVICE);
      PrintingProcesses.currentService().authorizeStation(id, token, session.getUser().getIdReference());
      QContext.setObject(PROVED_DEVICE, new Proof(session, id));
      PrintingControlAuthorization.record(PrintingTables.DEVICE, id);
      return id;
   }


   /** Inside a station request, a row that is not the proved device's own is refused. */
   static void requireOwn(String table, QRecord row) throws QException
   {
      String device = provedDevice();
      if(device != null && !device.equals(row.getValueString(PrintingTables.DEVICE.equals(table) ? "id" : "device_id")))
      {
         throw new QPermissionDeniedException("Record is not accessible");
      }
   }


   /** The proved device and the session that proved it; the session reference never leaves this thread's context. */
   private static final class Proof implements java.io.Serializable
   {
      private static final long serialVersionUID = 1L;
      private final transient @Nullable QSession session;
      private final String device;


      /** Record one successful proof. */
      private Proof(QSession session, String device)
      {
         this.session = session;
         this.device = device;
      }
   }
}
