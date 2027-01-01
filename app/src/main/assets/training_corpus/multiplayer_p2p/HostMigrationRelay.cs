using System.Collections.Generic;
using UnityEngine;

namespace Training.Multiplayer.P2P
{
    public class HostMigrationRelay : MonoBehaviour
    {
        public bool isCurrentHost;
        public int localPeerId;
        public int currentHostPeerId;
        public bool relayFallbackEnabled = true;
        public string transportBackend = "ENet";
        public float heartbeatTimeoutSeconds = 4.0f;

        private readonly List<int> activePeerTable = new List<int>();
        private readonly Dictionary<int, float> peerLastHeartbeat = new Dictionary<int, float>();

        public void RegisterPeer(int peerId)
        {
            if (!activePeerTable.Contains(peerId))
            {
                activePeerTable.Add(peerId);
                peerLastHeartbeat[peerId] = Time.time;
            }
        }

        public void MigrateHost()
        {
            int nextHost = ElectNewHost();
            currentHostPeerId = nextHost;
            isCurrentHost = (localPeerId == currentHostPeerId);
        }

        public int ElectNewHost()
        {
            if (activePeerTable.Count == 0) return localPeerId;
            activePeerTable.Sort();
            return activePeerTable[0];
        }

        public void SwitchToRelayFallback(string relayEndpoint)
        {
            if (!relayFallbackEnabled) return;
            transportBackend = relayEndpoint;
        }

        public void BroadcastPeerTableSync()
        {
            foreach (int peerId in activePeerTable)
            {
                peerLastHeartbeat[peerId] = Time.time;
            }
        }
    }
}
