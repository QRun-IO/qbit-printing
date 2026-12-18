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


import org.jspecify.annotations.Nullable;


/***************************************************************************
 ** The host's issuer of print station identities.
 **
 ** A print station is an unattended computer beside a printer. It does not
 ** run under a person's sign-in: it authenticates to the application as its
 ** own identity, which the host's identity provider issues and can revoke.
 ** This QBit does not know the provider; the host supplies this interface
 ** (PrintingService.withStationIdentities) and the QBit calls it when an
 ** administrator's station enrollment code is redeemed and when a station
 ** device is revoked.
 **
 ** A host that supplies no issuer has no station enrollment: the route
 ** answers 503 and nothing is created.
 ***************************************************************************/
public interface PrintingStationIdentities
{
   /***************************************************************************
    ** Create the identity of one station and return the credential its device
    ** stores. Called once per redeemed enrollment code, inside the enrollment
    ** transaction; if the enrollment then fails, revoke is called for the
    ** returned principal. The secret is returned to the device once and is
    ** never stored or logged by this QBit.
    ***************************************************************************/
   Issued issue(String stationName) throws Exception;



   /***************************************************************************
    ** End a station identity at the provider. Must be safe to repeat: it is
    ** called again when an administrator repeats a revoke that failed here.
    ***************************************************************************/
   void revoke(String principalId) throws Exception;



   /***************************************************************************
    ** One issued station identity.
    **
    ** principalId is the user reference the host gives a session authenticated
    ** with this credential (QSession.getUser().getIdReference()); the device is
    ** bound to it. username and secret are what the device presents to the
    ** identity provider; expiresAt is the secret's RFC3339 expiry, or null.
    ***************************************************************************/
   record Issued(String principalId, String username, String secret, @Nullable String expiresAt)
   {
      /** Refuse an identity a device could not be bound to or could not present. */
      public Issued
      {
         if(principalId == null || principalId.isBlank() || principalId.length() > 200 || username == null || username.isBlank() || username.length() > 200
            || secret == null || secret.isBlank() || secret.length() > 512 || (expiresAt != null && expiresAt.length() > 40))
         {
            throw new IllegalArgumentException("Invalid station identity");
         }
      }



      /** The secret never appears in logs or exception text. */
      @Override
      public String toString()
      {
         return "Printing station identity [redacted]";
      }
   }
}
