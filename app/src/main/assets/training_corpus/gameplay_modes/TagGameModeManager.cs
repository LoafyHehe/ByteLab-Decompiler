using System.Collections.Generic;
using UnityEngine;

namespace Training.Gameplay
{
    public class TagGameModeManager : MonoBehaviour
    {
        public float roundDurationSeconds = 180f;
        public int maxScoreLimit = 10;
        public int playerHealth = 100;
        public Transform[] spawnPoints;
        public GameObject cosmeticWardrobeRoot;
        public List<string> equippedCosmetics = new List<string>();
        public List<string> taggedPlayerIds = new List<string>();

        private float roundTimer;
        private int currentScore;
        private bool roundActive;

        public void StartRound()
        {
            roundActive = true;
            roundTimer = roundDurationSeconds;
            currentScore = 0;
        }

        public void ApplyTagDamage(string targetId, int damageAmount)
        {
            if (!roundActive) return;
            playerHealth = Mathf.Max(0, playerHealth - damageAmount);
            if (!taggedPlayerIds.Contains(targetId))
            {
                taggedPlayerIds.Add(targetId);
                currentScore++;
            }
        }

        public void RespawnAtCheckpoint(Transform playerRoot)
        {
            if (spawnPoints == null || spawnPoints.Length == 0) return;
            Transform chosen = spawnPoints[currentScore % spawnPoints.Length];
            playerRoot.position = chosen.position;
        }

        public void EquipCosmeticItem(string cosmeticId)
        {
            if (!equippedCosmetics.Contains(cosmeticId))
            {
                equippedCosmetics.Add(cosmeticId);
            }
        }
    }
}
