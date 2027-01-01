using UnityEngine;

namespace Training.Ui.Imgui
{
    public class DebugImguiOverlay : MonoBehaviour
    {
        public bool showOverlay = true;
        public Rect windowRect = new Rect(16f, 16f, 260f, 140f);
        private float smoothedFps = 60f;

        private void Update()
        {
            if (Time.deltaTime > 0f)
            {
                float current = 1f / Time.deltaTime;
                smoothedFps = Mathf.Lerp(smoothedFps, current, 0.1f);
            }
        }

        private void OnGUI()
        {
            if (!showOverlay) return;
            windowRect = GUI.Window(1001, windowRect, DrawOverlayWindow, "Debug Overlay");
        }

        private void DrawOverlayWindow(int id)
        {
            GUILayout.BeginVertical();
            GUILayout.Label($"FPS: {smoothedFps:F1}");
            if (GUILayout.Button("Hide Overlay"))
            {
                showOverlay = false;
            }
            GUILayout.EndVertical();
            GUI.DragWindow();
        }
    }
}
