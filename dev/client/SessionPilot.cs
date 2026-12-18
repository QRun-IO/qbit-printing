// Copyright 2026 Kingsrook, LLC
// SPDX-License-Identifier: Apache-2.0
using System.Globalization;
using System.Net;
using Qqq.PrintAgent.Core.Authentication;
using Qqq.PrintAgent.Core.Printing;
namespace Printing.Development;



/// <summary>Exercise pairing, saved-session recovery, device revocation and logout over loopback.</summary>
internal static class SessionPilot
{
   private static string s_stage = "setup";



   /// <summary>Use private pipes for the one-time test credentials. Emit only fixed milestones and error classifications.</summary>
   internal static async Task<int> RunAsync()
   {
      using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(90));
      CancellationToken token = timeout.Token;
      try
      {
         int port = int.Parse(await ReadAsync(token), CultureInfo.InvariantCulture);
         var origin = new Uri($"http://127.0.0.1:{port}/");
         string password = await ReadAsync(token);
         string code = await ReadAsync(token);
         (QqqSessionCredential saved, QqqDeviceCredential device) = await PairAsync(origin, password, code, token);
         await CheckConsumedCodeAsync(origin, password, code, token);
         Console.WriteLine("paired");
         Console.WriteLine(device.DeviceId);
         string jobId = await ReadAsync(token);
         using var resumed = new QqqSessionClient(origin, allowLoopbackHttp: true);
         s_stage = "restore";
         await resumed.RestoreSessionAsync(saved, token);
         QqqSessionBinding binding = await resumed.BindDeviceAsync(device, cancellationToken: token);
         if(!string.Equals(binding.DeviceId, device.DeviceId, StringComparison.Ordinal) || !string.Equals(binding.TenantId, "pilot", StringComparison.Ordinal))
         {
            throw new InvalidDataException();
         }
         using var api = PrintApiClient.ForSession(resumed);
         await ClaimAndDisconnectAsync(resumed, api, jobId, token);
         await using(Program.Connection connection = await Program.Connection.Open(resumed, token))
         {
            using PrintApiClient connected = PrintApiClient.ForSession(resumed).WithRealtime(connection.Channel, connection.Settings);
            await ExerciseJobAsync(connected, jobId, token);
         }
         Console.WriteLine("recovered");
         if(!string.Equals(await ReadAsync(token), "revoked", StringComparison.Ordinal))
         {
            throw new InvalidDataException();
         }
         await CheckRevocationAsync(origin, password, api, device, token);
         Console.WriteLine("revocation enforced");
         await resumed.SignOutAsync(token);
         await CheckSignOutAsync(origin, password, token);
         Console.WriteLine("signed out");
         return 0;
      }
      catch(Exception exception)
      {
         string category = exception switch
         {
            QqqSessionException session => session.Failure.ToString(),
            HttpRequestException http => http.StatusCode.ToString() ?? "transport",
            _ => exception.GetBaseException().GetType().Name,
         };
         Console.WriteLine($"FAIL {s_stage} {exception.GetType().Name} {category}");
         return 1;
      }
   }



   private static async Task<(QqqSessionCredential Saved, QqqDeviceCredential Device)> PairAsync(Uri origin, string password, string code, CancellationToken token)
   {
      s_stage = "login";
      using var client = new QqqSessionClient(origin, allowLoopbackHttp: true);
      await LoginAsync(client, password, token);
      using var api = PrintApiClient.ForSession(client);
      s_stage = "enroll";
      EnrollmentResponse enrollment = await api.EnrollAsync(new EnrollmentRequest(code, "Pilot", "qualification"), token);
      var proof = new QqqDeviceCredential(enrollment.DeviceId, enrollment.DeviceToken);
      s_stage = "bind";
      await client.BindDeviceAsync(proof, cancellationToken: token);
      s_stage = "inventory";
      await api.InventoryAsync([new PrinterInfo("synthetic", "Simulated", "fixture", "loopback", "READY", ["ZPL"])], token);
      return (client.ExportCredential(), proof);
   }



   private static async Task CheckConsumedCodeAsync(Uri origin, string password, string code, CancellationToken token)
   {
      s_stage = "consumed code";
      using var other = new QqqSessionClient(origin, allowLoopbackHttp: true);
      await LoginAsync(other, password, token);
      using var api = PrintApiClient.ForSession(other);
      await RequireDeniedAsync(() => api.EnrollAsync(new EnrollmentRequest(code, "Second device", "qualification"), token));
      await other.SignOutAsync(token);
   }



   private static async Task LoginAsync(QqqSessionClient client, string password, CancellationToken token)
   {
      await WorkloadDiscovery.DiscoverRealtimeAsync(client, token);
      await client.GetAuthenticationMetadataAsync(token);
      await client.SignInWithPasswordAsync("operator", password, token);
   }



   private static async Task ClaimAndDisconnectAsync(QqqSessionClient client, PrintApiClient api, string jobId, CancellationToken token)
   {
      s_stage = "offline claim";
      try
      {
         await api.ClaimAsync(token);
         throw new InvalidOperationException("A claim must require a ready realtime connection.");
      }
      catch(HttpRequestException ex) when(ex.StatusCode == HttpStatusCode.Conflict)
      {
         // Expected until the server receives STATE_APPLIED on an authenticated connection.
      }
      s_stage = "first connection";
      await using Program.Connection connection = await Program.Connection.Open(client, token);
      s_stage = "initial claim";
      PrintJob job = await api.ClaimAsync(token) ?? throw new InvalidDataException();
      if(!string.Equals(job.JobId, jobId, StringComparison.Ordinal))
      {
         throw new InvalidDataException();
      }
      // Disconnect before RECEIVED. The same assignment must be recoverable.
      s_stage = "reconnect";
   }



   private static async Task ExerciseJobAsync(PrintApiClient api, string jobId, CancellationToken token)
   {
      s_stage = "claim";
      await api.HeartbeatAsync(token);
      PrintJob job = await api.ClaimAsync(token) ?? throw new InvalidDataException();
      if(!string.Equals(job.JobId, jobId, StringComparison.Ordinal) || !string.Equals(job.PrinterId, "synthetic", StringComparison.Ordinal))
      {
         throw new InvalidDataException();
      }
      s_stage = "download";
      byte[] content = await api.DownloadAsync(job, token);
      if(!content.AsSpan().SequenceEqual("pilot"u8))
      {
         throw new InvalidDataException();
      }
      s_stage = "simulated receipt";
      var receipt = new PrintEvent(Guid.NewGuid().ToString("N"), "SPOOLED", SpoolerJobId: "simulated");
      await api.EventAsync(jobId, receipt, token);
      await api.EventAsync(jobId, receipt, token);
      if(await api.ClaimAsync(token) is not null)
      {
         throw new InvalidDataException();
      }
   }



   private static async Task CheckRevocationAsync(Uri origin, string password, PrintApiClient api, QqqDeviceCredential device, CancellationToken token)
   {
      s_stage = "revoked heartbeat";
      await RequireDeniedAsync(() => api.HeartbeatAsync(token));
      s_stage = "fresh login";
      using var fresh = new QqqSessionClient(origin, allowLoopbackHttp: true);
      await LoginAsync(fresh, password, token);
      s_stage = "revoked binding";
      await RequireDeniedAsync(() => fresh.BindDeviceAsync(device, cancellationToken: token));
      await fresh.SignOutAsync(token);
   }



   private static async Task CheckSignOutAsync(Uri origin, string password, CancellationToken token)
   {
      // Prove logout independently of device revocation with a fresh, unbound session.
      s_stage = "logout setup";
      using var client = new QqqSessionClient(origin, allowLoopbackHttp: true);
      await LoginAsync(client, password, token);
      QqqSessionCredential saved = client.ExportCredential();
      using var replay = new QqqSessionClient(origin, allowLoopbackHttp: true);
      await replay.RestoreSessionAsync(saved, token);
      s_stage = "sign out";
      await client.SignOutAsync(token);
      await RequireDeniedAsync(() => replay.RestoreSessionAsync(saved, token));
   }



   private static async Task RequireDeniedAsync(Func<Task> operation)
   {
      try
      {
         await operation();
      }
      catch(QqqSessionException ex) when(ex.Failure is QqqSessionException.FailureKind.AuthenticationRequired or QqqSessionException.FailureKind.PermissionDenied)
      {
         return;
      }
      catch(HttpRequestException ex) when(ex.StatusCode is HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden)
      {
         return;
      }
      throw new InvalidOperationException("Expected an authorization refusal.");
   }



   private static async Task<string> ReadAsync(CancellationToken token) =>
      await Console.In.ReadLineAsync(token) ?? throw new EndOfStreamException();
}
