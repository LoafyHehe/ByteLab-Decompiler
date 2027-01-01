using System.Collections.Generic;
using UnityEngine;

namespace Training.Multiplayer.P2P
{
    public class SteamEosP2pLobby : MonoBehaviour
    {
        public string eosProductUserId;
        public ulong steamLobbyId;
        public string socketName = "GameP2PSocket";
        public string natTypeLabel = "Open";
        public bool useRelayWhenNatStrict = true;

        private readonly List<ulong> steamPeerIds = new List<ulong>();
        private readonly List<string> eosPeerIds = new List<string>();

        public void AcceptP2PSessionWithUser(ulong remoteSteamId)
        {
            if (!steamPeerIds.Contains(remoteSteamId))
            {
                steamPeerIds.Add(remoteSteamId);
            }
        }

        public void SendSteamNetworkingMessage(ulong remoteSteamId, byte[] buffer)
        {
            _ = remoteSteamId;
            _ = buffer;
        }

        public void OnEosIncomingPeerConnectionRequest(string remoteProductUserId)
        {
            if (!eosPeerIds.Contains(remoteProductUserId))
            {
                eosPeerIds.Add(remoteProductUserId);
            }
        }

        public void SendEosP2PPacket(string remoteProductUserId, byte channel, byte[] data)
        {
            _ = remoteProductUserId;
            _ = channel;
            _ = data;
        }

        public void CloseP2PSession(ulong remoteSteamId)
        {
            steamPeerIds.Remove(remoteSteamId);
        }

        public void QueryNatType()
        {
            natTypeLabel = useRelayWhenNatStrict ? "Moderate" : "Strict";
        }
    }
}
