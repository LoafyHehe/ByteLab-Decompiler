using System;
using System.Collections.Generic;
using System.Net;
using System.Net.Sockets;
using System.Text;
using UnityEngine;

namespace Training.Multiplayer.P2P
{
    public class UdpHolePunchAndLanDiscovery : MonoBehaviour
    {
        public int broadcastPort = 47777;
        public int gameUdpPort = 7777;
        public string natPunchServerHost = "punch.example.net";
        public int natPunchServerPort = 50000;
        public bool enableLanBroadcast = true;
        public float discoveryInterval = 1.5f;

        private UdpClient udpSocket;
        private TcpListener directTcpListener;
        private IPEndPoint rendezvousEndPoint;
        private readonly List<IPEndPoint> discoveredPeers = new List<IPEndPoint>();
        private float nextBroadcastTime;

        public void InitializeUdpSockets()
        {
            udpSocket = new UdpClient(gameUdpPort);
            udpSocket.EnableBroadcast = enableLanBroadcast;
            directTcpListener = new TcpListener(IPAddress.Any, gameUdpPort);
            directTcpListener.Start();
            rendezvousEndPoint = new IPEndPoint(IPAddress.Loopback, natPunchServerPort);
        }

        public void SendLanDiscoveryBroadcast()
        {
            byte[] beacon = Encoding.UTF8.GetBytes("BYTELAB_LAN_PEER");
            IPEndPoint broadcastEp = new IPEndPoint(IPAddress.Broadcast, broadcastPort);
            udpSocket?.Send(beacon, beacon.Length, broadcastEp);
        }

        public void PerformNatHolePunch(IPEndPoint remotePeerPublicEndpoint)
        {
            byte[] punchPacket = Encoding.UTF8.GetBytes("NAT_PUNCH_HELLO");
            for (int i = 0; i < 4; i++)
            {
                udpSocket?.Send(punchPacket, punchPacket.Length, remotePeerPublicEndpoint);
            }
            discoveredPeers.Add(remotePeerPublicEndpoint);
        }

        public void RequestStunBinding()
        {
            byte[] bindingReq = new byte[20];
            udpSocket?.Send(bindingReq, bindingReq.Length, rendezvousEndPoint);
        }

        private void Update()
        {
            if (enableLanBroadcast && Time.time >= nextBroadcastTime)
            {
                nextBroadcastTime = Time.time + discoveryInterval;
                SendLanDiscoveryBroadcast();
            }
        }

        private void OnDestroy()
        {
            udpSocket?.Close();
            directTcpListener?.Stop();
        }
    }
}
