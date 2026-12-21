using UnityEngine;

public class PlayerSpinner : MonoBehaviour
{
    public float rotationSpeed = 45.0f;

    void Update()
    {
        transform.Rotate(0f, rotationSpeed * Time.deltaTime, 0f);
    }
}
