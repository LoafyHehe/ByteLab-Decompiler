using UnityEngine;
using UnityEngine.UIElements;

namespace Training.Ui.Toolkit
{
    public class UiToolkitSettingsDocument : MonoBehaviour
    {
        public UIDocument uiDocument;

        private VisualElement rootVisualElement;
        private Button applyButton;
        private Button closeButton;
        private SliderInt fpsLimitSlider;
        private Toggle vsyncToggle;
        private DropdownField resolutionDropdown;
        private Label statusLabel;

        private void OnEnable()
        {
            rootVisualElement = uiDocument.rootVisualElement;
            applyButton = rootVisualElement.Q<Button>("apply-button");
            closeButton = rootVisualElement.Q<Button>("close-button");
            fpsLimitSlider = rootVisualElement.Q<SliderInt>("fps-slider");
            vsyncToggle = rootVisualElement.Q<Toggle>("vsync-toggle");
            resolutionDropdown = rootVisualElement.Q<DropdownField>("resolution-dropdown");
            statusLabel = rootVisualElement.Q<Label>("status-label");

            applyButton?.RegisterCallback<ClickEvent>(OnApplyClicked);
            closeButton?.RegisterCallback<ClickEvent>(OnCloseClicked);
        }

        private void OnApplyClicked(ClickEvent evt)
        {
            if (statusLabel != null)
            {
                statusLabel.text = "Settings saved.";
            }
        }

        private void OnCloseClicked(ClickEvent evt)
        {
            rootVisualElement.style.display = DisplayStyle.None;
        }
    }
}
