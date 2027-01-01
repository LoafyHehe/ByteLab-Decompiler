using UnityEngine;
using UnityEngine.XR;

namespace Training.Movement.Vr
{
    public class HandClimbAndArmSwing : MonoBehaviour
    {
        public SphereCollider headCollider;
        public CapsuleCollider bodyCollider;
        public Transform leftHandFollower;
        public Transform rightHandFollower;
        public Transform leftHandTransform;
        public Transform rightHandTransform;
        public Rigidbody playerRigidBody;

        public float maxArmLength = 1.5f;
        public float unclipDistance = 1f;
        public float jumpMultiplier = 1.15f;
        public float maxJumpSpeed = 6.5f;
        public float velocityLimit = 0.4f;
        public float defaultSlideFactor = 0.03f;
        public float defaultPrecision = 0.995f;
        public LayerMask locomotionEnabledLayers;

        public Vector3 lastLeftHandPosition;
        public Vector3 lastRightHandPosition;
        public Vector3 lastHeadPosition;
        public Vector3 currentVelocity;
        public bool wasLeftHandTouching;
        public bool wasRightHandTouching;
        public bool isClimbing;
        public bool isRightHandGripHeld;
        public bool isLeftHandGripHeld;

        private void FixedUpdate()
        {
            UpdateHandLocomotion();
            UpdateClimbingGrab();
            AverageHandVelocity();
        }

        private void UpdateHandLocomotion()
        {
            Vector3 leftDelta = lastLeftHandPosition - leftHandTransform.position;
            Vector3 rightDelta = lastRightHandPosition - rightHandTransform.position;
            if (Physics.SphereCast(lastLeftHandPosition, 0.08f, leftDelta.normalized, out RaycastHit hitLeft, leftDelta.magnitude, locomotionEnabledLayers))
            {
                wasLeftHandTouching = true;
                playerRigidBody.velocity = Vector3.ClampMagnitude(currentVelocity * jumpMultiplier, maxJumpSpeed);
            }
            if (Physics.SphereCast(lastRightHandPosition, 0.08f, rightDelta.normalized, out RaycastHit hitRight, rightDelta.magnitude, locomotionEnabledLayers))
            {
                wasRightHandTouching = true;
            }
            lastLeftHandPosition = leftHandFollower.position;
            lastRightHandPosition = rightHandFollower.position;
            lastHeadPosition = headCollider.transform.position;
        }

        private void UpdateClimbingGrab()
        {
            InputDevice left = InputDevices.GetDeviceAtXRNode(XRNode.LeftHand);
            InputDevice right = InputDevices.GetDeviceAtXRNode(XRNode.RightHand);
            left.TryGetFeatureValue(CommonUsages.gripButton, out isLeftHandGripHeld);
            right.TryGetFeatureValue(CommonUsages.gripButton, out isRightHandGripHeld);
            isClimbing = isLeftHandGripHeld || isRightHandGripHeld;
        }

        private void AverageHandVelocity()
        {
            Vector3 headDisplacement = headCollider.transform.position - lastHeadPosition;
            currentVelocity = headDisplacement / Mathf.Max(Time.fixedDeltaTime, 0.001f);
        }
    }
}
