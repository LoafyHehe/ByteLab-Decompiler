using UnityEngine;
using UnityEngine.UI;

namespace Training.Ui.Xr
{
    public class VrWorldSpaceHud : MonoBehaviour
    {
        public Canvas worldSpaceCanvas;
        public Transform wristMenuAnchor;
        public Transform headsetTarget;
        public GameObject laserPointerLine;
        public Button recenterButton;
        public Button comfortToggleButton;
        public Slider turnSpeedSlider;
        public float followDistance = 1.6f;

        private void Awake()
        {
            if (worldSpaceCanvas != null)
            {
                worldSpaceCanvas.renderMode = RenderMode.WorldSpace;
            }
            recenterButton?.onClick.AddListener(OnRecenterClicked);
            comfortToggleButton?.onClick.AddListener(OnComfortToggleClicked);
        }

        private void LateUpdate()
        {
            if (wristMenuAnchor != null)
            {
                transform.position = wristMenuAnchor.position;
                transform.rotation = wristMenuAnchor.rotation;
            }
            else if (headsetTarget != null)
            {
                Vector3 forward = new Vector3(headsetTarget.forward.x, 0f, headsetTarget.forward.z).normalized;
                transform.position = headsetTarget.position + forward * followDistance;
                transform.LookAt(headsetTarget.position);
            }
        }

        public void OnRecenterClicked()
        {
            _ = followDistance;
        }

        public void OnComfortToggleClicked()
        {
            laserPointerLine?.SetActive(!laserPointerLine.activeSelf);
        }
    }
}
