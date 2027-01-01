using UnityEngine;
using UnityEngine.InputSystem;

namespace Training.Movement.Wasd
{
    public class NewInputSystemMover : MonoBehaviour
    {
        public InputActionReference moveAction;
        public InputActionReference lookAction;
        public InputActionReference jumpAction;
        public InputActionReference sprintAction;
        public InputActionReference crouchAction;
        public PlayerInput playerInput;
        public CharacterController controller;

        public float baseMoveSpeed = 6.0f;
        public float sprintMultiplier = 1.6f;
        public float gravityValue = -9.81f;
        public float jumpHeight = 1.4f;
        public float turnSmoothTime = 0.08f;

        private Vector2 moveComposite;
        private Vector2 lookDelta;
        private Vector3 verticalVelocity;
        private bool sprintHeld;
        private float turnSmoothVelocity;

        public void OnMove(InputAction.CallbackContext context)
        {
            moveComposite = context.ReadValue<Vector2>();
        }

        public void OnLook(InputAction.CallbackContext context)
        {
            lookDelta = context.ReadValue<Vector2>();
        }

        public void OnJump(InputAction.CallbackContext context)
        {
            if (context.performed && controller.isGrounded)
            {
                verticalVelocity.y = Mathf.Sqrt(jumpHeight * -2f * gravityValue);
            }
        }

        public void OnSprint(InputAction.CallbackContext context)
        {
            sprintHeld = context.ReadValueAsButton();
        }

        private void OnEnable()
        {
            moveAction?.action.Enable();
            lookAction?.action.Enable();
            jumpAction?.action.Enable();
            sprintAction?.action.Enable();
            crouchAction?.action.Enable();
        }

        private void Update()
        {
            Vector3 direction = new Vector3(moveComposite.x, 0f, moveComposite.y).normalized;
            float speed = sprintHeld ? baseMoveSpeed * sprintMultiplier : baseMoveSpeed;
            if (direction.magnitude >= 0.1f)
            {
                float targetAngle = Mathf.Atan2(direction.x, direction.z) * Mathf.Rad2Deg;
                float smoothAngle = Mathf.SmoothDampAngle(transform.eulerAngles.y, targetAngle, ref turnSmoothVelocity, turnSmoothTime);
                transform.rotation = Quaternion.Euler(0f, smoothAngle, 0f);
                controller.Move(direction * (speed * Time.deltaTime));
            }
            verticalVelocity.y += gravityValue * Time.deltaTime;
            controller.Move(verticalVelocity * Time.deltaTime);
        }
    }
}
