using System;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Security.Cryptography;
using System.Threading;
using System.Threading.Tasks;

namespace OpenAugi
{
    /// <summary>HTTP helpers. Every file download is written to a temporary file and checked before it is kept.</summary>
    static class Net
    {
        static readonly TimeSpan Stall = TimeSpan.FromSeconds(45);
        public static readonly HttpClient Client;

        static Net()
        {
            ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12;
            ServicePointManager.DefaultConnectionLimit = 32;
            var handler = new HttpClientHandler { AutomaticDecompression = DecompressionMethods.GZip | DecompressionMethods.Deflate };
            Client = new HttpClient(handler) { Timeout = Timeout.InfiniteTimeSpan };
            Client.DefaultRequestHeaders.UserAgent.ParseAdd("OpenAugi-Launcher/" + Brand.LauncherVersion);
        }

        public static async Task<string> GetString(string url, CancellationToken cancel)
        {
            using (var timeout = CancellationTokenSource.CreateLinkedTokenSource(cancel))
            {
                timeout.CancelAfter(TimeSpan.FromSeconds(60));
                using (var response = await Client.GetAsync(url, timeout.Token).ConfigureAwait(false))
                {
                    if (!response.IsSuccessStatusCode)
                    {
                        throw new IOException("HTTP " + (int)response.StatusCode + " von " + new Uri(url).Host + ".");
                    }
                    return await response.Content.ReadAsStringAsync().ConfigureAwait(false);
                }
            }
        }

        /// <summary>
        /// Downloads <paramref name="url"/> to <paramref name="target"/>, verifying the size (when known) and the
        /// hash (SHA1 or SHA256, when given). <paramref name="progress"/> receives byte deltas and is rewound on retries.
        /// </summary>
        public static async Task Download(string url, string target, string algorithm, string expectedHash, long expectedSize,
            Action<long> progress, CancellationToken cancel)
        {
            Directory.CreateDirectory(Path.GetDirectoryName(target));
            string part = target + ".part";
            Exception last = null;
            for (int attempt = 1; attempt <= 3; attempt++)
            {
                long received = 0;
                Action<long> counting = delta =>
                {
                    received += delta;
                    if (progress != null) progress(delta);
                };
                try
                {
                    await DownloadOnce(url, part, algorithm, expectedHash, expectedSize, counting, cancel).ConfigureAwait(false);
                    if (File.Exists(target)) File.Delete(target);
                    File.Move(part, target);
                    return;
                }
                catch (OperationCanceledException) when (cancel.IsCancellationRequested)
                {
                    TryDelete(part);
                    throw;
                }
                catch (Exception error) when (error is IOException || error is HttpRequestException
                    || error is OperationCanceledException || error is ObjectDisposedException || error is WebException)
                {
                    last = error;
                    TryDelete(part);
                    if (progress != null && received != 0) progress(-received);
                    if (attempt < 3) await Task.Delay(1500 * attempt, cancel).ConfigureAwait(false);
                }
            }
            throw new IOException("Download fehlgeschlagen: " + Path.GetFileName(target) + " (" + Log.Describe(last) + ")", last);
        }

        static async Task DownloadOnce(string url, string part, string algorithm, string expectedHash, long expectedSize,
            Action<long> progress, CancellationToken cancel)
        {
            long received = 0;
            using (var hash = algorithm == null ? null : HashAlgorithm.Create(algorithm))
            using (var stalled = CancellationTokenSource.CreateLinkedTokenSource(cancel))
            {
                stalled.CancelAfter(TimeSpan.FromSeconds(60));
                using (var response = await Client.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, stalled.Token).ConfigureAwait(false))
                {
                    if (!response.IsSuccessStatusCode)
                    {
                        throw new IOException("HTTP " + (int)response.StatusCode + " von " + response.RequestMessage.RequestUri.Host);
                    }
                    // Reads on a network stream ignore tokens, so a stall disposes the response instead.
                    using (stalled.Token.Register(response.Dispose))
                    using (var input = await response.Content.ReadAsStreamAsync().ConfigureAwait(false))
                    using (var output = new FileStream(part, FileMode.Create, FileAccess.Write, FileShare.None, 81920, true))
                    {
                        var buffer = new byte[81920];
                        while (true)
                        {
                            stalled.CancelAfter(Stall);
                            int read = await input.ReadAsync(buffer, 0, buffer.Length, stalled.Token).ConfigureAwait(false);
                            if (read <= 0) break;
                            await output.WriteAsync(buffer, 0, read, cancel).ConfigureAwait(false);
                            if (hash != null) hash.TransformBlock(buffer, 0, read, null, 0);
                            received += read;
                            if (progress != null) progress(read);
                        }
                    }
                }
                cancel.ThrowIfCancellationRequested();
                if (expectedSize > 0 && received != expectedSize)
                {
                    throw new IOException("Unvollständig (" + received + " von " + expectedSize + " Bytes)");
                }
                if (hash != null)
                {
                    hash.TransformFinalBlock(new byte[0], 0, 0);
                    if (!string.IsNullOrEmpty(expectedHash) && !string.Equals(Hex(hash.Hash), expectedHash, StringComparison.OrdinalIgnoreCase))
                    {
                        throw new IOException("Prüfsumme stimmt nicht");
                    }
                }
            }
        }

        public static string FileHash(string file, string algorithm)
        {
            using (var hash = HashAlgorithm.Create(algorithm))
            using (var stream = new FileStream(file, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete, 81920))
            {
                return Hex(hash.ComputeHash(stream));
            }
        }

        public static string Hex(byte[] bytes)
        {
            var chars = new char[bytes.Length * 2];
            for (int i = 0; i < bytes.Length; i++)
            {
                chars[i * 2] = "0123456789abcdef"[bytes[i] >> 4];
                chars[i * 2 + 1] = "0123456789abcdef"[bytes[i] & 15];
            }
            return new string(chars);
        }

        public static void TryDelete(string file)
        {
            try
            {
                if (File.Exists(file)) File.Delete(file);
            }
            catch (Exception)
            {
            }
        }
    }
}
