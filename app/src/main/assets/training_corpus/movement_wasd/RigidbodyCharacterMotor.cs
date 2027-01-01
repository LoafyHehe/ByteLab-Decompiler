using UnityEngine;

namespace Training.Movement.Wasd
{
    [RequireComponent(typeof(Rigidbody))]
    public class RigidbodyCharacterMotor : MonoBehaviour
    {
        public float moveSpeed = 7.5f;
        public float maxVelocity = 12f;
        public float groundDrag = 6f;
        public float airMultiplier = 0.45f;
        public float jumpForce = 8f;
        public float dashImpulse = 16f;
        public float slopeLimit = 45f;
        public float playerHeight = 2f;
        public KeyCode jumpKey = KeyCode.Space;
        public KeyCode sprintKey = KeyCode.LeftShift;
        public KeyCode dashKey = KeyCode.Q;
        public KeyCode slideKey = KeyCode.LeftControl;

        private Rigidbody rb;
        private Vector2 keyboardInput;
        private Vector3 moveVector;
        private bool isGrounded;
        private bool isSliding;
        private float coyoteTimer;

        private void Start()
        {
            rb = GetComponent<Rigidbody>();
            rb.freezeRotation = true;
        }

        private void Update()
        {
            ReadKeyboardAxes();
            CheckGroundedRaycast();
            if (Input.GetKeyDown(jumpKey) && coyoteTimer > 0f)
            {
                PerformJump();
            }
            if (Input.GetKeyDown(dashKey))
            {
                PerformDash();
            }
            isSliding = Input.GetKey(slideKey);
        }

        private void FixedUpdate()
        {
            ApplyMovementForce();
            ClampHorizontalVelocity();
        }

        private void ReadKeyboardAxes()
        {
            float strafe = Input.GetAxis("Horizontal");
            float forward = Input.GetAxis("Vertical");
            keyboardInput = new Vector2(strafe, forward);
            moveVector = (transform.forward * keyboardInput.y + transform.right * keyboardInput.x).normalized;
        }

        private void CheckGroundedRaycast()
        {
            isGrounded = Physics.Raycast(transform.position, Vector3.down, playerHeight * 0.5f + 0.25f);
            coyoteTimer = isGrounded ? 0.12f : coyoteTimer - Time.deltaTime;
            rb.drag = isGrounded && !isSliding ? groundDrag : 0.2f;
        }

        private void ApplyMovementForce()
        {
            float multiplier = isGrounded ? 10f : 10f * airMultiplier;
            rb.AddForce(moveVector * (moveSpeed * multiplier), ForceMode.Force);
        }

        private void PerformJump()
        {
            rb.velocity = new Vector3(rb.velocity.x, 0f, rb.velocity.z);
            rb.AddForce(transform.up * jumpForce, ForceMode.Impulse);
            coyoteTimer = 0f;
        }

        private void PerformDash()
        {
            rb.AddForce(moveVector * dashImpulse, ForceMode.Impulse);
        }

        private void ClampHorizontalVelocity()
        {
            Vector3 flatVel = new Vector3(rb.velocity.x, 0f, rb.velocity.z);
            if (flatVel.magnitude > maxVelocity)
            {
                Vector3 limited = flatVel.normalized * maxVelocity;
                rb.velocity = new Vector3(limited.x, rb.velocity.y, limited.z);
            }
        }
    }
}
