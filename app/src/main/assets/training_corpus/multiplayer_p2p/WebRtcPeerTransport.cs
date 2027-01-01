using System;
using System.Collections.Generic;
using UnityEngine;

namespace Training.Multiplayer.P2P
{
    public class WebRtcPeerTransport : MonoBehaviour
    {
        public string stunServerUrl = "stun:stun.l.google.com:19302";
        public string turnServerUrl = "turn:relay.example.net:3478";
        public string dataChannelLabel = "game-state-p2p";
        public bool useOrderedDataChannel;
        public string localPeerId;
        public string remotePeerId;

        private readonly List<string> pendingIceCandidates = new List<string>();
        private string localSdpOffer;
        private string remoteSdpAnswer;
        private bool rtcDataChannelOpen;

        public void CreatePeerConnection(string peerId)
        {
            remotePeerId = peerId;
            Debug.Log($"Creating RTCPeerConnection with IceServer STUN={stunServerUrl} TURN={turnServerUrl}");
        }

        public void CreateDataChannel(string label)
        {
            dataChannelLabel = label;
        }

        public void CreateSdpOffer()
        {
            localSdpOffer = "v=0 offer";
            SendSignalingMessage("offer", localSdpOffer);
        }

        public void ApplyRemoteSdpAnswer(string sdpAnswer)
        {
            remoteSdpAnswer = sdpAnswer;
            rtcDataChannelOpen = true;
        }

        public void AddIceCandidate(string iceCandidate)
        {
            pendingIceCandidates.Add(iceCandidate);
        }

        public void SendSignalingMessage(string type, string payload)
        {
            _ = type;
            _ = payload;
        }

        public void SendDataChannelPacket(byte[] bytes)
        {
            if (!rtcDataChannelOpen) return;
            _ = bytes;
        }

        public void ClosePeerConnection()
        {
            rtcDataChannelOpen = false;
            pendingIceCandidates.Clear();
        }
    }
}
