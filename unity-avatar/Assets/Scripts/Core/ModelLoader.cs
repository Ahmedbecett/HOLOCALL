using UnityEngine;
using UnityEngine.Networking;
using System;
using System.IO;
using System.Threading.Tasks;

namespace HOLOCALL.AvatarEngine
{
    /// <summary>
    /// Handles loading GLB/GLTF avatar models at runtime.
    /// Supports loading from URL, local file, or byte array.
    /// </summary>
    public class ModelLoader : MonoBehaviour
    {
        [Header("Settings")]
        [SerializeField] private string cacheDirectory = "Avatars";
        [SerializeField] private long maxCacheSizeBytes = 500 * 1024 * 1024; // 500MB

        private string cachePath;
        private GameObject currentModel;

        public void Initialize()
        {
            cachePath = Path.Combine(Application.persistentDataPath, cacheDirectory);
            if (!Directory.Exists(cachePath))
            {
                Directory.CreateDirectory(cachePath);
            }
        }

        /// <summary>
        /// Load a GLB model from URL with progress tracking.
        /// </summary>
        public async void LoadModel(
            string url,
            Action<float> onLoadProgress,
            Action<AvatarData> onSuccess,
            Action<string> onError)
        {
            try
            {
                onLoadProgress?.Invoke(0.1f);

                // Download the model
                byte[] modelData;
                string cachedFile = GetCachedFilePath(url);

                if (File.Exists(cachedFile))
                {
                    modelData = await Task.Run(() => File.ReadAllBytes(cachedFile));
                    onLoadProgress?.Invoke(0.5f);
                }
                else
                {
                    using (var request = UnityWebRequest.Get(url))
                    {
                        var operation = request.SendWebRequest();

                        while (!operation.isDone)
                        {
                            onLoadProgress?.Invoke(0.1f + operation.progress * 0.4f);
                            await Task.Yield();
                        }

                        if (request.result != UnityWebRequest.Result.Success)
                        {
                            onError?.Invoke($"Download failed: {request.error}");
                            return;
                        }

                        modelData = request.downloadHandler.data;
                        onLoadProgress?.Invoke(0.5f);

                        // Cache the file
                        await CacheFile(url, modelData);
                    }
                }

                onLoadProgress?.Invoke(0.6f);

                // Parse and instantiate the GLB model
                // In production, this would use a GLTF parser library
                AvatarData avatarData = await ParseAndInstantiate(modelData);

                onLoadProgress?.Invoke(1.0f);
                onSuccess?.Invoke(avatarData);
            }
            catch (Exception ex)
            {
                onError?.Invoke($"Load error: {ex.Message}");
            }
        }

        private async Task<AvatarData> ParseAndInstantiate(byte[] glbData)
        {
            // TODO: Implement GLB parsing
            // Use a library like GLTFast or GLTFSharp
            // For now, create a placeholder

            await Task.Yield();

            var avatarData = new AvatarData
            {
                modelInstance = new GameObject("Avatar"),
                blendShapes = new BlendShapeData(),
            };

            return avatarData;
        }

        public void UnloadModel(AvatarData avatarData)
        {
            if (avatarData?.modelInstance != null)
            {
                Destroy(avatarData.modelInstance);
            }
        }

        private string GetCachedFilePath(string url)
        {
            string hash = url.GetHashCode().ToString("X8");
            return Path.Combine(cachePath, $"{hash}.glb");
        }

        private async Task CacheFile(string url, byte[] data)
        {
            string filePath = GetCachedFilePath(url);
            await Task.Run(() => File.WriteAllBytes(filePath, data));
            ManageCacheSize();
        }

        private void ManageCacheSize()
        {
            var dir = new DirectoryInfo(cachePath);
            var files = dir.GetFiles("*.glb");
            long totalSize = 0;
            foreach (var f in files) totalSize += f.Length;

            while (totalSize > maxCacheSizeBytes && files.Length > 1)
            {
                var oldest = GetOldestFile(files);
                if (oldest != null)
                {
                    totalSize -= oldest.Length;
                    oldest.Delete();
                }
                files = dir.GetFiles("*.glb");
            }
        }

        private FileInfo GetOldestFile(FileInfo[] files)
        {
            FileInfo oldest = null;
            foreach (var f in files)
            {
                if (oldest == null || f.LastWriteTime < oldest.LastWriteTime)
                    oldest = f;
            }
            return oldest;
        }
    }
}
