using UnityEngine;
using UnityEngine.UI;
using UnityEngine.EventSystems;

namespace Training.Ui.UGui
{
    public class MainMenuCanvasUi : MonoBehaviour
    {
        public Canvas rootCanvas;
        public CanvasScaler canvasScaler;
        public GraphicRaycaster graphicRaycaster;
        public EventSystem eventSystem;
        public RectTransform mainPanel;
        public GameObject settingsDialog;
        public Button playButton;
        public Button settingsButton;
        public Button quitButton;
        public Slider volumeSlider;
        public Toggle fullscreenToggle;
        public Dropdown qualityDropdown;
        public Image backgroundBanner;

        private void Awake()
        {
            playButton?.onClick.AddListener(OnPlayClicked);
            settingsButton?.onClick.AddListener(OpenSettingsDialog);
            quitButton?.onClick.AddListener(OnQuitClicked);
            volumeSlider?.onValueChanged.AddListener(OnVolumeChanged);
        }

        public void OnPlayClicked()
        {
            mainPanel.gameObject.SetActive(false);
        }

        public void OpenSettingsDialog()
        {
            settingsDialog.SetActive(true);
        }

        public void OnVolumeChanged(float value)
        {
            AudioListener.volume = value;
        }

        public void OnQuitClicked()
        {
            Application.Quit();
        }
    }
}
