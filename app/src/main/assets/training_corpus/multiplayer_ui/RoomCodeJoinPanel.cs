using UnityEngine;
using UnityEngine.UI;
using TMPro;

namespace Training.Ui.Multiplayer
{
    public class RoomCodeJoinPanel : MonoBehaviour
    {
        public TMP_InputField roomCodeInput;
        public TMP_InputField directIpAddressInput;
        public TMP_InputField serverPasswordInput;
        public TMP_Dropdown regionDropdown;
        public Toggle privateRoomToggle;
        public Button joinByCodeButton;
        public Button directPeerConnectButton;
        public Button openServerBrowserButton;
        public Button startMatchmakingButton;
        public TMP_Text matchmakingErrorBanner;
        public GameObject serverListModal;

        public void OnJoinByRoomCode()
        {
            string code = roomCodeInput.text.Trim().ToUpperInvariant();
            if (string.IsNullOrEmpty(code))
            {
                matchmakingErrorBanner.text = "Enter a room code.";
            }
        }

        public void OnDirectPeerConnect()
        {
            string ip = directIpAddressInput.text.Trim();
            matchmakingErrorBanner.text = $"Connecting P2P to {ip}...";
        }

        public void OnOpenServerBrowser()
        {
            serverListModal.SetActive(true);
        }

        public void OnStartMatchmakingQueue()
        {
            matchmakingErrorBanner.text = "Searching public rooms...";
        }
    }
}
