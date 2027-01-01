using UnityEngine;
using UnityEngine.UI;
using TMPro;

namespace Training.Ui.Multiplayer
{
    public class MultiplayerLobbyUi : MonoBehaviour
    {
        public Canvas lobbyCanvas;
        public RectTransform playerListContainer;
        public GameObject playerRowPrefab;
        public Button hostLobbyButton;
        public Button joinLobbyButton;
        public Button readyToggleButton;
        public Button leaveRoomButton;
        public TMP_Text connectionStatusText;
        public TMP_Text roomNameLabel;
        public TMP_Text pingIndicatorText;
        public TMP_Text playerCountText;

        private bool isLocalPlayerReady;

        private void Awake()
        {
            hostLobbyButton?.onClick.AddListener(OnHostLobbyClicked);
            joinLobbyButton?.onClick.AddListener(OnJoinLobbyClicked);
            readyToggleButton?.onClick.AddListener(OnReadyToggleClicked);
            leaveRoomButton?.onClick.AddListener(OnLeaveRoomClicked);
        }

        public void OnHostLobbyClicked()
        {
            connectionStatusText.text = "Hosting multiplayer lobby...";
        }

        public void OnJoinLobbyClicked()
        {
            connectionStatusText.text = "Joining lobby session...";
        }

        public void OnReadyToggleClicked()
        {
            isLocalPlayerReady = !isLocalPlayerReady;
        }

        public void OnLeaveRoomClicked()
        {
            roomNameLabel.text = "Not in room";
        }

        public void RefreshPlayerList(int currentPlayers, int maxPlayers, int pingMs)
        {
            playerCountText.text = $"{currentPlayers}/{maxPlayers}";
            pingIndicatorText.text = $"{pingMs} ms";
        }
    }
}
