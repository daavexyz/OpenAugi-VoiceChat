using System;
using System.Collections.Generic;
using System.Threading;
using System.Threading.Tasks;

namespace OpenAugi
{
    sealed class ReleaseAsset
    {
        public string Name;
        public string Url;
        public long Size;
        /// <summary>Lower-case hex SHA-256 from GitHub's asset digest, or null when GitHub has none.</summary>
        public string Sha256;
    }

    sealed class Release
    {
        public string Tag;
        public readonly List<ReleaseAsset> Assets = new List<ReleaseAsset>();

        public ReleaseAsset Find(string name)
        {
            return Assets.Find(asset => string.Equals(asset.Name, name, StringComparison.OrdinalIgnoreCase));
        }

        public ReleaseAsset Require(string name)
        {
            var asset = Find(name);
            if (asset == null) throw new InvalidOperationException("Das Release " + Tag + " enthält " + name + " nicht.");
            return asset;
        }

        public static async Task<Release> Latest(CancellationToken cancel)
        {
            string text = await Net.GetString("https://api.github.com/repos/" + Brand.Repo + "/releases/latest", cancel).ConfigureAwait(false);
            var json = Json.ParseObject(text);
            var release = new Release { Tag = json.Str("tag_name") };
            if (string.IsNullOrEmpty(release.Tag)) throw new FormatException("GitHub hat kein Release geliefert.");
            foreach (var item in json.Arr("assets"))
            {
                var asset = item as Dictionary<string, object>;
                if (asset == null) continue;
                string digest = asset.Str("digest");
                release.Assets.Add(new ReleaseAsset
                {
                    Name = asset.Str("name"),
                    Url = asset.Str("browser_download_url"),
                    Size = asset.Long("size"),
                    Sha256 = digest != null && digest.StartsWith("sha256:", StringComparison.OrdinalIgnoreCase)
                        ? digest.Substring(7).ToLowerInvariant()
                        : null,
                });
            }
            return release;
        }
    }
}
