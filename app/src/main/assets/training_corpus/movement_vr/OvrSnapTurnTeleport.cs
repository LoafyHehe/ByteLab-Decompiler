using UnityEngine;

namespace Training.Movement.Vr
{
    public class OvrSnapTurnTeleport : MonoBehaviour
    {
        public Transform trackingSpace;
        public Transform centerEyeAnchor;
        public Transform leftHandAnchor;
        public Transform rightHandAnchor;
        public LineRenderer teleportArcRenderer;
        public GameObject teleportReticle;

        public float maxTeleportDistance = 12f;
        public float snapTurnDegrees = 30f;
        public float triggerThreshold = 0.65f;
        public float comfortVignetteIntensity = 0.45f;
        public bool teleportActive;
        public LayerMask teleportGroundMask;

        private Vector3 pendingTeleportPoint;
        private bool canSnapTurn = true;

        private void Update()
        {
            HandleOvrSnapTurn();
            HandleTeleportPointer();
            TriggerControllerHaptics();
        }

        private void HandleOvrSnapTurn()
        {
            Vector2 stick = OVRInput.Get(OVRInput.Axis2D.PrimaryThumbstick, OVRInput.Controller.RTouch);
            if (Mathf.Abs(stick.x) > 0.75f && canSnapTurn)
            {
                float angle = stick.x > 0f ? snapTurnDegrees : -snapTurnDegrees;
                trackingSpace.RotateAround(centerEyeAnchor.position, Vector3.up, angle);
                canSnapTurn = false;
            }
            else if (Mathf.Abs(stick.x) < 0.2f)
            {
                canSnapTurn = true;
            }
        }

        private void HandleTeleportPointer()
        {
            float indexTrigger = OVRInput.Get(OVRInput.Axis1D.PrimaryIndexTrigger, OVRInput.Controller.LTouch);
            if (indexTrigger > triggerThreshold)
            {
                teleportActive = true;
                if (Physics.Raycast(leftHandAnchor.position, leftHandAnchor.forward, out RaycastHit hit, maxTeleportDistance, teleportGroundMask))
                {
                    pendingTeleportPoint = hit.point;
                    teleportReticle.SetActive(true);
                    teleportReticle.transform.position = pendingTeleportPoint;
                }
            }
            else if (teleportActive)
            {
                trackingSpace.position = new Vector3(pendingTeleportPoint.x, trackingSpace.position.y, pendingTeleportPoint.z);
                teleportReticle.SetActive(false);
                teleportActive = false;
            }
        }

        private void TriggerControllerHaptics()
        {
            OVRInput.SetControllerVibration(0.1f, teleportActive ? 0.2f : 0f, OVRInput.Controller.LTouch);
        }
    }

    public static class OVRInput
    {
        public enum Controller { LTouch, RTouch }
        public enum Axis1D { PrimaryIndexTrigger }
        public enum Axis2D { PrimaryThumbstick }
        public static Vector2 Get(Axis2D a, Controller c) => Vector2.zero;
        public static float Get(Axis1D a, Controller c) => 0f;
        public static void SetControllerVibration(float freq, float amp, Controller c) { }
    }
}
