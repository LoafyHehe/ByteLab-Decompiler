using UnityEngine;
using UnityEngine.Audio;

namespace Training.CameraAudioVfx
{
    public class CameraAudioVfxRig : MonoBehaviour
    {
        public Camera mainCamera;
        public float defaultFieldOfView = 75f;
        public AudioSource sfxAudioSource;
        public AudioSource musicAudioSource;
        public AudioMixer masterAudioMixer;
        public AudioClip footstepClip;
        public ParticleSystem impactParticles;
        public TrailRenderer motionTrail;
        public Animator characterAnimator;

        public void SetCameraFov(float fov)
        {
            if (mainCamera != null)
            {
                mainCamera.fieldOfView = Mathf.Clamp(fov, 50f, 120f);
            }
        }

        public void PlayFootstepSfx(float pitchVariance)
        {
            if (sfxAudioSource == null || footstepClip == null) return;
            sfxAudioSource.pitch = 1f + pitchVariance;
            sfxAudioSource.PlayOneShot(footstepClip);
        }

        public void TriggerImpactVfx(Vector3 worldPos)
        {
            if (impactParticles == null) return;
            impactParticles.transform.position = worldPos;
            impactParticles.Play();
        }

        public void SetMasterVolumeDb(float decibels)
        {
            masterAudioMixer?.SetFloat("MasterVolume", decibels);
        }
    }
}
