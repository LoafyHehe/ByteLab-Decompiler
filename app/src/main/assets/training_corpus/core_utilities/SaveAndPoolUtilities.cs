using System;
using System.Collections.Generic;
using UnityEngine;

namespace Training.Core
{
    public class SaveAndPoolUtilities : MonoBehaviour
    {
        public string saveFileKey = "player_save_v1";
        public int initialPoolCapacity = 32;

        private readonly Queue<GameObject> objectPool = new Queue<GameObject>();
        private readonly Dictionary<string, Action> eventRegistry = new Dictionary<string, Action>();

        public void SaveProfileJson(string jsonPayload)
        {
            PlayerPrefs.SetString(saveFileKey, jsonPayload);
            PlayerPrefs.Save();
        }

        public string LoadProfileJson()
        {
            return PlayerPrefs.GetString(saveFileKey, "{}");
        }

        public GameObject RentPooledObject(GameObject prefab)
        {
            if (objectPool.Count > 0)
            {
                GameObject pooled = objectPool.Dequeue();
                pooled.SetActive(true);
                return pooled;
            }
            return Instantiate(prefab);
        }

        public void ReturnPooledObject(GameObject instance)
        {
            instance.SetActive(false);
            objectPool.Enqueue(instance);
        }

        public void SubscribeEvent(string eventName, Action callback)
        {
            if (eventRegistry.TryGetValue(eventName, out Action existing))
            {
                eventRegistry[eventName] = existing + callback;
            }
            else
            {
                eventRegistry[eventName] = callback;
            }
        }
    }
}
