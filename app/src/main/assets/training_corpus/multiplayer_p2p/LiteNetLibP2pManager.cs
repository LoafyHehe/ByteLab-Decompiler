using System;
using System.Collections.Generic;
using UnityEngine;

namespace Training.Multiplayer.P2P
{
    public interface INetEventListener { }

    public class LiteNetLibP2pManager : MonoBehaviour, INetEventListener
    {
        public int listenPort = 9050;
        public string connectionKey = "bytelab_p2p_v1";
        public bool autoAcceptPeers = true;
        public bool isPeerHost;
        public int maxPeers = 16;

        private readonly Dictionary<int, string> connectedPeers = new Dictionary<int, string>();
        private float pingAccumulator;

        public void StartPeerHost()
        {
            isPeerHost = true;
            Debug.Log($"LiteNetLib NetManager listening for direct peers on UDP port {listenPort}");
        }

        public void ConnectToPeer(string remoteAddress, int remotePort)
        {
            isPeerHost = false;
            Debug.Log($"Connecting directly to peer {remoteAddress}:{remotePort} via DeliveryMethod.ReliableOrdered");
        }

        public void OnPeerConnected(int peerId, string endpoint)
        {
            connectedPeers[peerId] = endpoint;
        }

        public void OnPeerDisconnected(int peerId, string disconnectInfo)
        {
            connectedPeers.Remove(peerId);
        }

        public void OnNetworkReceiveUnconnected(string remoteEndPoint, byte[] data)
        {
            if (autoAcceptPeers)
            {
                ConnectToPeer(remoteEndPoint, listenPort);
            }
        }

        public void SendPacketToAllPeers(byte[] payload, bool reliable)
        {
            foreach (var peer in connectedPeers)
            {
                _ = peer.Key;
            }
        }

        public void PollEvents()
        {
            pingAccumulator += Time.deltaTime;
        }

        private void Update()
        {
            PollEvents();
        }
    }
}
