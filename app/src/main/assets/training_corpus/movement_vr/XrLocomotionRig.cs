using UnityEngine;
using UnityEngine.XR;
using Unity.XR.CoreUtils;

namespace Training.Movement.Vr
{
    public class XrLocomotionRig : MonoBehaviour
    {
        public XROrigin xrOrigin;
        public CharacterController bodyController;
        public XRNode moveHandNode = XRNode.LeftHand;
        public XRNode turnHandNode = XRNode.RightHand;
        public Transform headTransform;
        public Transform leftControllerTransform;
        public Transform rightControllerTransform;

        public float continuousMoveSpeed = 3.2f;
        public float snapTurnAngle = 45f;
        public float smoothTurnSpeed = 90f;
        public bool useSnapTurn = true;
        public float turnCooldown = 0.35f;

        private Vector2 primary2DAxis;
        private Vector2 rightThumbstick;
        private float lastSnapTime;
        private InputDevice leftDevice;
        private InputDevice rightDevice;

        private void Update()
        {
            leftDevice = InputDevices.GetDeviceAtXRNode(moveHandNode);
            rightDevice = InputDevices.GetDeviceAtXRNode(turnHandNode);

            UpdateContinuousMove();
            UpdateTurnLocomotion();
            FollowHeadsetHeight();
        }

        private void UpdateContinuousMove()
        {
            if (leftDevice.TryGetFeatureValue(CommonUsages.primary2DAxis, out primary2DAxis))
            {
                Quaternion headYaw = Quaternion.Euler(0f, headTransform.eulerAngles.y, 0f);
                Vector3 direction = headYaw * new Vector3(primary2DAxis.x, 0f, primary2DAxis.y);
                bodyController.Move(direction * (continuousMoveSpeed * Time.deltaTime));
            }
        }

        private void UpdateTurnLocomotion()
        {
            if (!rightDevice.TryGetFeatureValue(CommonUsages.primary2DAxis, out rightThumbstick)) return;
            if (useSnapTurn)
            {
                if (Mathf.Abs(rightThumbstick.x) > 0.7f && Time.time - lastSnapTime > turnCooldown)
                {
                    float delta = rightThumbstick.x > 0 ? snapTurnAngle : -snapTurnAngle;
                    xrOrigin.RotateAroundCameraUsingOriginUp(delta);
                    lastSnapTime = Time.time;
                }
            }
            else if (Mathf.Abs(rightThumbstick.x) > 0.15f)
            {
                xrOrigin.RotateAroundCameraUsingOriginUp(rightThumbstick.x * smoothTurnSpeed * Time.deltaTime);
            }
        }

        private void FollowHeadsetHeight()
        {
            bodyController.height = Mathf.Clamp(xrOrigin.CameraInOriginSpaceHeight, 0.8f, 2.2f);
            Vector3 capsuleCenter = transform.InverseTransformPoint(headTransform.position);
            bodyController.center = new Vector3(capsuleCenter.x, bodyController.height * 0.5f, capsuleCenter.z);
        }
    }
}
