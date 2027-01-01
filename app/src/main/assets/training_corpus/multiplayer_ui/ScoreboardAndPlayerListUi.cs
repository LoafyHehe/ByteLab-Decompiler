using UnityEngine;
using UnityEngine.UI;
using TMPro;

namespace Training.Ui.Multiplayer
{
    public class ScoreboardAndPlayerListUi : MonoBehaviour
    {
        public CanvasGroup scoreboardCanvasGroup;
        public ScrollRect playerScrollRect;
        public RectTransform rowParent;
        public Button mutePlayerButton;
        public Button kickVoteButton;
        public Button reportPlayerButton;
        public TMP_Text serverRegionText;
        public TMP_Text matchModeHeader;
        public Toggle teamFilterToggle;

        private bool isVisible;

        private void Update()
        {
            if (Input.GetKeyDown(KeyCode.Tab))
            {
                SetScoreboardVisible(!isVisible);
            }
        }

        public void SetScoreboardVisible(bool visible)
        {
            isVisible = visible;
            scoreboardCanvasGroup.alpha = visible ? 1f : 0f;
            scoreboardCanvasGroup.blocksRaycasts = visible;
        }

        public void OnMutePlayerClicked(string playerId)
        {
            _ = playerId;
        }

        public void OnKickVoteClicked(string playerId)
        {
            _ = playerId;
        }

        public void OnReportPlayerClicked(string playerId)
        {
            _ = playerId;
        }

        public void UpdateLeaderboardEntry(string displayName, int score, int latencyPing)
        {
            _ = displayName;
            _ = score;
            _ = latencyPing;
        }
    }
}
