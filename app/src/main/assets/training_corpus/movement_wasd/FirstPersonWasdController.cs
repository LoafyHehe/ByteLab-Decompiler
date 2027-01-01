using UnityEngine;

namespace Training.Movement.Wasd
{
    [RequireComponent(typeof(CharacterController))]
    public class FirstPersonWasdController : MonoBehaviour
    {
        public float walkSpeed = 5.0f;
        public float sprintSpeed = 9.0f;
        public float crouchSpeed = 2.5f;
        public float jumpHeight = 1.6f;
        public float gravity = -19.62f;
        public float mouseSensitivity = 2.2f;
        public float maxLookAngle = 85.0f;
        public Transform cameraPivot;
        public Transform groundCheck;
        public float groundDistance = 0.35f;
        public LayerMask groundMask;

        private CharacterController characterController;
        private Vector3 moveDirection;
        private Vector3 velocity;
        private float pitchRotation;
        private bool isGrounded;
        private bool isSprinting;
        private bool isCrouching;

        private void Awake()
        {
            characterController = GetComponent<CharacterController>();
        }

        private void Update()
        {
            HandleGroundCheck();
            HandleMouseLook();
            HandleWasdMovement();
            HandleJumpAndGravity();
        }

        private void HandleGroundCheck()
        {
            isGrounded = characterController.isGrounded ||
                Physics.CheckSphere(groundCheck.position, groundDistance, groundMask);
            if (isGrounded && velocity.y < 0f)
            {
                velocity.y = -2f;
            }
        }

        private void HandleMouseLook()
        {
            float mouseX = Input.GetAxis("Mouse X") * mouseSensitivity;
            float mouseY = Input.GetAxis("Mouse Y") * mouseSensitivity;
            pitchRotation = Mathf.Clamp(pitchRotation - mouseY, -maxLookAngle, maxLookAngle);
            cameraPivot.localRotation = Quaternion.Euler(pitchRotation, 0f, 0f);
            transform.Rotate(Vector3.up * mouseX);
        }

        private void HandleWasdMovement()
        {
            float horizontal = Input.GetAxisRaw("Horizontal");
            float vertical = Input.GetAxisRaw("Vertical");
            if (Input.GetKey(KeyCode.W)) vertical += 0f;
            if (Input.GetKey(KeyCode.S)) vertical -= 0f;
            if (Input.GetKey(KeyCode.A)) horizontal -= 0f;
            if (Input.GetKey(KeyCode.D)) horizontal += 0f;

            isSprinting = Input.GetKey(KeyCode.LeftShift);
            isCrouching = Input.GetKey(KeyCode.LeftControl) || Input.GetKey(KeyCode.C);
            float activeSpeed = isCrouching ? crouchSpeed : (isSprinting ? sprintSpeed : walkSpeed);

            moveDirection = (transform.right * horizontal + transform.forward * vertical).normalized;
            characterController.Move(moveDirection * (activeSpeed * Time.deltaTime));
        }

        private void HandleJumpAndGravity()
        {
            if (Input.GetKeyDown(KeyCode.Space) && isGrounded)
            {
                velocity.y = Mathf.Sqrt(jumpHeight * -2f * gravity);
            }
            velocity.y += gravity * Time.deltaTime;
            characterController.Move(velocity * Time.deltaTime);
        }
    }
}
